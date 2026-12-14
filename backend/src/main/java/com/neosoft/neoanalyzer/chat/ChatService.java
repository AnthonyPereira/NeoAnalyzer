package com.neosoft.neoanalyzer.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.neosoft.neoanalyzer.security.SecretMasker;
import com.neosoft.neoanalyzer.inventory.InventoryQueries;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Chat sourcé (E7-02 à E7-04) : routeur factuel (base, sans modèle), puis recherche plein texte (+ embeddings),
 * puis réponse du modèle limitée aux extraits retrouvés.
 */
@Service
public class ChatService {

    public static final String NOT_FOUND_TEXT = "Je ne trouve pas d'élément dans le code analysé.";
    static final String NO_LLM_TEXT = "IA non configurée : voici les passages les plus pertinents du code analysé.";
    static final int TOP_K = 8;
    private static final int CANDIDATES = 30;
    private static final int EXCERPT_CHARS = 2500;
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private static final String LATEST_DONE = "(SELECT MAX(id) AS analysis_id, repo_id FROM analyses WHERE status = 'DONE' GROUP BY repo_id)";

    private static final Pattern VULN = Pattern.compile(
            "^quel(?:le)?s?\\s+(?:applis?|applications?|projets?|depots?)\\b.*\\b(?:dependance|librairie|bibliotheque|composant)s?\\b.*\\bvulnerables?\\b.*");
    private static final Pattern COUNT_REPOS = Pattern.compile("^combien\\s+(?:de\\s+)?(?:depots?|projets?|applications?|applis?|repos?)\\b(.*)$");
    private static final Pattern COUNT_USING = Pattern.compile(
            "^combien\\s+(?:de\\s+)?(?:projets?|applications?|applis?|depots?|repos?)\\s+(?:utilisent|utilise|contiennent|embarquent)\\s+(.+?)\\s*\\??$");
    private static final Pattern MANAGES = Pattern.compile(
            "^quel(?:le)?s?\\s+(?:applications?|applis?|projets?)\\s+(?:gere|gerent|traite|traitent)\\s+(?:les\\s+|la\\s+|le\\s+|l'|des\\s+|du\\s+)?(.+?)\\s*\\??$");
    private static final Pattern USING = Pattern.compile(
            "^quel(?:le)?s?\\s+(?:sont\\s+les\\s+)?(?:projets?|applications?|applis?|depots?|repos?)\\s+"
                    + "(?:utilisent|utilise|contiennent|embarquent|reposent\\s+sur|sont\\s+en|ont\\s+(?:un|une)\\s+front(?:-?end)?)\\s+(.+?)\\s*\\??$");
    private static final Pattern ENDPOINTS = Pattern.compile("^quel(?:le)?s?\\s+(?:sont\\s+(?:tous\\s+)?)?(?:les\\s+)?endpoints?\\b(.*)$");
    private static final Pattern CLASSES = Pattern.compile("\\bcombien\\s+(?:de\\s+)?(?:classes|types)\\b");
    private static final Pattern FINDINGS = Pattern.compile(
            "^quel(?:le)?s?\\s+(?:sont\\s+les\\s+)?(?:failles?|vulnerabilites?|alertes?)\\b(.*)$");
    private static final Set<String> ENDPOINT_FILLER = Set.of("expose", "exposes", "exposent", "exposee", "exposees", "disponible",
            "disponibles", "existent", "existant", "existants", "par", "de", "dans", "l", "la", "le", "les", "du", "api", "application",
            "appli", "projet", "depot", "ce", "cette", "cet", "rest", "http", "sont", "et", "a", "d", "au", "ci", "dessus");

    /** Reste de phrase neutre derrière « combien de dépôts… » : tout autre mot (ex. « java », « gèrent ») renvoie vers la recherche. */
    private static final Set<String> REPO_FILLER = Set.of("y", "a", "t", "il", "sont", "connus", "connu", "connait", "analyses",
            "analyse", "analysee", "au", "total", "dans", "la", "base", "actuellement", "ici", "present", "presents", "enregistres",
            "referencies", "existant", "existants", "tu", "ce", "moment", "aujourd");

    /** Mots de liaison derrière « combien de projets … » (« sont en java », « en python »). */
    private static final Set<String> LINK_WORDS = Set.of("en", "ecrit", "ecrite");

    private static final Set<String> STOPWORDS = Set.of("les", "des", "une", "est", "que", "qui", "quoi", "quel", "quels", "quelle",
            "quelles", "dans", "pour", "par", "sur", "avec", "sans", "sont", "etre", "avoir", "fait", "comment", "ou", "ont", "aux",
            "mais", "donc", "car", "cet", "cette", "ces", "son", "ses", "leur", "leurs", "nous", "vous", "ils", "elles", "plus", "moins",
            "tout", "tous", "toute", "toutes", "pas", "est-ce", "entre", "chez", "vers", "afin", "lors", "peut", "doit", "etait", "ete",
            "the", "and", "quand", "alors", "cela", "ceci", "dont", "ainsi", "sous", "depuis", "selon", "faut", "gere", "gerer",
            "existe", "existent", "expose", "exposent", "utilise", "utilisent", "permet", "permettent", "determine", "represente");

    /** Pont français -> anglais : le code est rédigé en anglais, les questions en français. */
    private static final Map<String, List<String>> SYNONYMS = Map.ofEntries(
            Map.entry("prix", List.of("price")), Map.entry("tarif", List.of("price", "rate")), Map.entry("passe", List.of("password")),
            Map.entry("mdp", List.of("password")), Map.entry("utilisateur", List.of("user")), Map.entry("commande", List.of("order")),
            Map.entry("remise", List.of("discount")), Map.entry("entreprise", List.of("company")), Map.entry("solde", List.of("balance")),
            Map.entry("virement", List.of("transfer")), Map.entry("compte", List.of("account")), Map.entry("connexion", List.of("login")),
            Map.entry("tentative", List.of("attempt")), Map.entry("produit", List.of("product")), Map.entry("jeton", List.of("token")),
            Map.entry("authentification", List.of("auth", "authentication")), Map.entry("panier", List.of("cart")),
            Map.entry("paiement", List.of("payment")), Map.entry("client", List.of("customer")), Map.entry("ecriture", List.of("entry")),
            Map.entry("livre", List.of("ledger")), Map.entry("facture", List.of("invoice")), Map.entry("administrateur", List.of("admin")),
            Map.entry("duree", List.of("expiration", "ttl")), Map.entry("limite", List.of("limit")), Map.entry("suffisant", List.of("insufficient")),
            Map.entry("verifie", List.of("check", "verify")), Map.entry("calcule", List.of("calculate")), Map.entry("doublon", List.of("idempotency")),
            Map.entry("fois", List.of("idempotency")), Map.entry("role", List.of("role")), Map.entry("deux", List.of("two", "totp")),
            Map.entry("facteurs", List.of("totp", "2fa")), Map.entry("routes", List.of("requestMatchers")), Map.entry("administrateurs", List.of("admin")));

    record Candidate(long id, String kind, String label, String filePath, Integer start, Integer end, String content, long analysisId) {
        ChatSource source() {
            return new ChatSource(kind, label, analysisId, filePath, start);
        }
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final InventoryQueries inventory;
    private final LlmClient llm;
    private final TokenBudget budget;

    public ChatService(JdbcTemplate jdbc, JsonMapper mapper, InventoryQueries inventory, LlmClient llm, TokenBudget budget) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.inventory = inventory;
        this.llm = llm;
        this.budget = budget;
    }

    // ---------------------------------------------------------------- point d'entrée

    public ChatResponse ask(String question, Long analysisId) {
        long t0 = System.nanoTime();
        ChatResponse r = route(question, analysisId);
        if (r == null) {
            r = answerFromSearch(question, analysisId);
        }
        return new ChatResponse(SecretMasker.maskInText(r.answer()), r.kind(), r.sources(), (System.nanoTime() - t0) / 1_000_000);
    }

    private static ChatResponse notFound() {
        return new ChatResponse(NOT_FOUND_TEXT, "NOT_FOUND", List.of(), 0);
    }

    private static ChatResponse fact(String answer, List<ChatSource> sources) {
        return new ChatResponse(answer, "FACT", sources, 0);
    }

    // ---------------------------------------------------------------- routeur factuel (sans modèle)

    ChatResponse route(String question, Long analysisId) {
        String q = ChatText.normalize(question).trim();
        Matcher m;
        if (VULN.matcher(q).matches()) {
            return vulnerableApps(q, analysisId);
        }
        if ((m = COUNT_USING.matcher(q)).matches()) {
            return reposUsing(cleanTech(m.group(1)), true);
        }
        if ((m = COUNT_REPOS.matcher(q)).matches() && reposRemainderIsNeutral(m.group(1))) {
            return countRepos();
        }
        if ((m = COUNT_REPOS.matcher(q)).matches()) {
            ChatResponse byTech = countReposUsingTech(m.group(1));
            if (byTech != null) {
                return byTech;
            }
        }
        if ((m = MANAGES.matcher(q)).matches()) {
            return whoManages(m.group(1));
        }
        if ((m = USING.matcher(q)).matches()) {
            return reposUsing(cleanTech(m.group(1)), false);
        }
        if (analysisId != null) {
            if ((m = ENDPOINTS.matcher(q)).matches() && endpointsRemainderIsEmpty(m.group(1), analysisId)) {
                return listEndpoints(analysisId);
            }
            if (CLASSES.matcher(q).find()) {
                return countClasses(analysisId);
            }
            if ((m = FINDINGS.matcher(q)).matches()) {
                return findings(analysisId, q.contains("critique"));
            }
        }
        return null;
    }

    /** Vrai si le reste de phrase derrière « combien de dépôts » n'apporte aucun critère de filtrage. */
    static boolean reposRemainderIsNeutral(String rest) {
        for (String w : rest.split("[^a-z0-9]+")) {
            if (!w.isEmpty() && !REPO_FILLER.contains(w)) {
                return false;
            }
        }
        return true;
    }

    /** « Combien de projets sont en Java ? » : question factuelle répondue depuis la base via reposUsing ;
     *  null si le reste de phrase ne se réduit pas à un seul terme de technologie. */
    private ChatResponse countReposUsingTech(String rest) {
        List<String> words = new ArrayList<>();
        for (String w : rest.split("[^a-z0-9]+")) {
            if (!w.isEmpty() && !REPO_FILLER.contains(w) && !LINK_WORDS.contains(w)) {
                words.add(w);
            }
        }
        return words.size() == 1 ? reposUsing(words.get(0), true) : null;
    }

    private static String cleanTech(String x) {
        String s = x.trim().replaceAll("^(?:un|une|le|la|les|du|de la|des|d'|l')\\s*", "");
        s = s.replaceAll("\\b(?:front-?end|front|back-?end|backend)\\b", " ").replaceAll("^(?:un|une|le|la|les|du|des)\\s+", "")
                .replaceAll("\\s+", " ").trim();
        return s.replaceAll("[?.!]+$", "").trim();
    }

    /** Null si rien n'est trouvé : on retombe sur la recherche (jamais d'absence affirmée en FACT). */
    private ChatResponse reposUsing(String tech, boolean count) {
        List<InventoryQueries.TechUsage> usage = inventory.reposUsing(tech);
        if (usage.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder((count ? usage.size() + " projet(s) utilisent « " + tech + " » :"
                : "Projets utilisant « " + tech + " » (" + usage.size() + ") :"));
        List<ChatSource> src = new ArrayList<>();
        for (InventoryQueries.TechUsage u : usage) {
            sb.append("\n- ").append(u.repoName());
            if (u.version() != null && !u.version().isBlank()) {
                sb.append(" (version ").append(u.version()).append(')');
            }
            src.add(new ChatSource("FICHE", u.repoName(), u.analysisId(), u.sourceFile(), null));
        }
        return fact(sb.toString(), src);
    }

    private ChatResponse countRepos() {
        Integer total = jdbc.queryForObject("SELECT count(*) FROM repos", Integer.class);
        Integer analyzed = jdbc.queryForObject(
                "SELECT count(DISTINCT a.repo_id) FROM analyses a JOIN repos r ON r.id = a.repo_id "
                        + "WHERE a.status = 'DONE'", Integer.class);
        return fact(total + " dépôt(s) connu(s), dont " + analyzed + " analysé(s).",
                List.of(new ChatSource("FICHE", "Tableau de bord du patrimoine", null, null, null)));
    }

    private ChatResponse vulnerableApps(String q, Long analysisId) {
        String sev = q.contains("critique") ? "CRITICAL" : (q.contains("haute") || q.contains("elevee")) ? "HIGH" : null;
        String sql = "SELECT r.name, l.analysis_id, v.name, v.version, v.vuln_id, v.severity FROM vulnerabilities v JOIN "
                + LATEST_DONE + " l ON l.analysis_id = v.analysis_id JOIN repos r ON r.id = l.repo_id"
                + (sev == null ? "" : " WHERE upper(v.severity) = '" + sev + "'") + " ORDER BY r.name, v.cvss_score DESC, v.id";
        List<Object[]> rows = jdbc.query(sql, (rs, i) -> new Object[] {rs.getString(1), rs.getLong(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6)});
        String what = sev == null ? "une dépendance vulnérable" : "une dépendance vulnérable de sévérité " + sev;
        if (rows.isEmpty()) {
            if (analysisId == null) {
                return summarizeOsvStatuses(what);
            }
            if (!isOsvChecked(analysisId)) {
                return fact("Dépendances vulnérables : non vérifié — la vérification OSV.dev n'a pas abouti pour cette analyse.",
                        List.of());
            }
            return fact("Aucune application analysée n'a " + what + ".", List.of());
        }
        Map<String, List<Object[]>> byRepo = new LinkedHashMap<>();
        rows.forEach(r -> byRepo.computeIfAbsent((String) r[0], k -> new ArrayList<>()).add(r));
        StringBuilder sb = new StringBuilder("Applications ayant " + what + " (" + byRepo.size() + ") :");
        List<ChatSource> src = new ArrayList<>();
        byRepo.forEach((repo, list) -> {
            sb.append("\n- ").append(repo).append(" : ").append(list.size()).append(" vulnérabilité(s), p. ex. ")
                    .append(list.get(0)[2]).append(' ').append(list.get(0)[3] == null ? "" : list.get(0)[3]).append(" (")
                    .append(list.get(0)[4]).append(')');
            src.add(new ChatSource("FICHE", repo, (Long) list.get(0)[1], null, null));
        });
        return fact(sb.toString(), src);
    }

    /** Vrai si la table ai_results contient une entrée OSV_STATUS marquée checked (sinon : non vérifié). */
    private boolean isOsvChecked(long analysisId) {
        List<String> rows = jdbc.query("SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'OSV_STATUS' AND item_key = ''",
                (rs, i) -> rs.getString(1), analysisId);
        if (rows.isEmpty()) {
            return false;
        }
        try {
            return mapper.readTree(rows.get(0)).path("checked").asBoolean(false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Question globale (analysisId null) : statut OSV agrégé des dernières analyses terminées,
     *  distinguant vérifié / non vérifié / partiellement vérifié (aucun « oui » sans vérification). */
    private ChatResponse summarizeOsvStatuses(String what) {
        List<Object[]> rows = jdbc.query("SELECT r.name, l.analysis_id, a.json FROM " + LATEST_DONE
                + " l JOIN repos r ON r.id = l.repo_id LEFT JOIN ai_results a ON a.analysis_id = l.analysis_id "
                + "AND a.kind = 'OSV_STATUS' AND a.item_key = '' ORDER BY r.name",
                (rs, i) -> new Object[] {rs.getString(1), rs.getLong(2), rs.getString(3)});
        List<String> notVerified = new ArrayList<>();
        List<String> partial = new ArrayList<>();
        int verified = 0;
        for (Object[] row : rows) {
            boolean ok = false;
            if (row[2] != null) {
                try {
                    JsonNode n = mapper.readTree((String) row[2]);
                    ok = n.path("checked").asBoolean(false);
                    if (ok && n.path("uncheckedDependencies").asInt(0) > 0) {
                        partial.add((String) row[0]);
                        continue;
                    }
                } catch (RuntimeException e) {
                    log.debug("OSV_STATUS illisible : {}", e.getMessage());
                }
            }
            if (ok) {
                verified++;
            } else {
                notVerified.add((String) row[0]);
            }
        }
        if (notVerified.isEmpty() && partial.isEmpty()) {
            return fact("Aucune application analysée n'a " + what + " (vérification OSV.dev aboutie pour "
                    + verified + " analyse(s)).", List.of());
        }
        StringBuilder sb = new StringBuilder("Dépendances vulnérables : vérification OSV.dev partiellement aboutie ("
                + verified + "/" + rows.size() + " analyse(s) vérifiée(s)).");
        if (!partial.isEmpty()) {
            sb.append(" Dépendances non vérifiées (versions en plage) pour : ").append(String.join(", ", partial)).append('.');
        }
        if (!notVerified.isEmpty()) {
            sb.append(" Non vérifié pour : ").append(String.join(", ", notVerified)).append('.');
        }
        return fact(sb.toString(), List.of());
    }

    /** Statut de l'étape « Scan sécurité » pour une analyse, ou null si l'étape n'existe pas. */
    private String findSecurityStepStatus(long analysisId) {
        List<String> l = jdbc.query("SELECT status FROM analysis_steps WHERE analysis_id = ? AND step = ?",
                (rs, i) -> rs.getString(1), analysisId, "Scan sécurité");
        return l.isEmpty() ? null : l.get(0);
    }

    private ChatResponse whoManages(String subject) {
        String word = subject.replaceAll("[?.!]+$", "").trim();
        Set<String> variants = new LinkedHashSet<>();
        for (String w : word.split("[^a-z0-9]+")) {
            if (w.length() < 3 || STOPWORDS.contains(w)) {
                continue;
            }
            String stem = stem(w);
            variants.add(stem);
            variants.addAll(SYNONYMS.getOrDefault(stem, List.of()).stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        }
        if (variants.isEmpty()) {
            return notFound();
        }
        List<Object[]> profiles = jdbc.query("SELECT r.name, l.analysis_id, a.json FROM " + LATEST_DONE
                + " l JOIN repos r ON r.id = l.repo_id JOIN ai_results a ON a.analysis_id = l.analysis_id AND a.kind = 'REPO_PROFILE' "
                + "ORDER BY r.name", (rs, i) -> new Object[] {rs.getString(1), rs.getLong(2), rs.getString(3)});
        StringBuilder sb = new StringBuilder();
        List<ChatSource> src = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (Object[] p : profiles) {
            try {
                JsonNode n = mapper.readTree((String) p[2]);
                List<String> feats = new ArrayList<>();
                n.path("keyFeatures").forEach(k -> feats.add(k.asString("")));
                String domain = n.path("domain").asString("");
                String summary = n.path("summary").asString("");
                String text = ChatText.normalize(domain + " " + summary + " " + String.join(" ", feats));
                if (variants.stream().anyMatch(text::contains)) {
                    sb.append("\n- ").append(p[0]).append(" : domaine « ").append(domain).append(" » — ").append(summary);
                    src.add(new ChatSource("FICHE", (String) p[0], (Long) p[1], null, null));
                    seen.add((Long) p[1]);
                }
            } catch (Exception e) {
                log.debug("Profil illisible : {}", e.getMessage());
            }
        }
        StringBuilder ent = new StringBuilder();
        for (String v : variants) {
            if (v.length() < 4) {
                continue;
            }
            List<Object[]> types = jdbc.query("SELECT r.name, l.analysis_id, t.fqn, t.file_path, t.start_line FROM " + LATEST_DONE
                    + " l JOIN repos r ON r.id = l.repo_id JOIN java_types t ON t.analysis_id = l.analysis_id "
                    + "WHERE lower(t.name) LIKE ? ORDER BY r.name, t.fan_in DESC LIMIT 5", (rs, i) -> new Object[] {rs.getString(1),
                    rs.getLong(2), rs.getString(3), rs.getString(4), rs.getInt(5)}, "%" + v + "%");
            for (Object[] t : types) {
                ent.append("\n- ").append(t[0]).append(" : ").append(t[2]).append(" (").append(t[3]).append(':').append(t[4]).append(')');
                src.add(new ChatSource("CODE", (String) t[2], (Long) t[1], (String) t[3], (Integer) t[4]));
            }
        }
        if (sb.length() == 0 && ent.length() == 0) {
            return notFound();
        }
        StringBuilder out = new StringBuilder("D'après les profils générés par l'IA (déduction, à vérifier) pour « " + word + " » :");
        out.append(sb.length() == 0 ? "\n(aucun profil ne le mentionne)" : sb);
        if (ent.length() > 0) {
            out.append("\nEntités du code dont le nom correspond :").append(ent);
        }
        return new ChatResponse(out.toString(), "DEDUCTION", src, 0);
    }

    private boolean endpointsRemainderIsEmpty(String rest, long analysisId) {
        List<String> names = jdbc.queryForList("SELECT r.name FROM analyses a JOIN repos r ON r.id = a.repo_id WHERE a.id = ?",
                String.class, analysisId);
        Set<String> filler = new LinkedHashSet<>(ENDPOINT_FILLER);
        names.forEach(n -> {
            for (String w : ChatText.normalize(n).split("[^a-z0-9]+")) {
                filler.add(w);
            }
        });
        for (String w : rest.split("[^a-z0-9]+")) {
            if (!w.isEmpty() && !filler.contains(w)) {
                return false;
            }
        }
        return true;
    }

    private ChatResponse listEndpoints(long analysisId) {
        List<Object[]> rows = jdbc.query("SELECT http_method, path, controller_fqn, method_name, file_path, line FROM endpoints "
                + "WHERE analysis_id = ? ORDER BY path, http_method", (rs, i) -> new Object[] {rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getString(5), rs.getObject(6)}, analysisId);
        if (rows.isEmpty()) {
            return fact("Aucun endpoint trouvé dans cette analyse.", List.of());
        }
        StringBuilder sb = new StringBuilder("Endpoints exposés (" + rows.size() + ") :");
        List<ChatSource> src = new ArrayList<>();
        for (Object[] r : rows) {
            String lbl = r[0] + " " + r[1];
            sb.append("\n- ").append(lbl).append(" → ").append(r[2]).append('#').append(r[3]).append(" (").append(r[4])
                    .append(r[5] == null ? "" : ":" + r[5]).append(')');
            if (src.size() < 40) {
                src.add(new ChatSource("CODE", lbl, analysisId, (String) r[4], r[5] == null ? null : ((Number) r[5]).intValue()));
            }
        }
        return fact(sb.toString(), src);
    }

    private ChatResponse countClasses(long analysisId) {
        Map<String, Integer> byKind = new LinkedHashMap<>();
        jdbc.query("SELECT kind, count(*) FROM java_types WHERE analysis_id = ? GROUP BY kind ORDER BY kind",
                rs -> {
                    byKind.put(rs.getString(1), rs.getInt(2));
                }, analysisId);
        int total = byKind.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0) {
            return fact("Aucun type Java trouvé dans cette analyse.", List.of());
        }
        int classes = byKind.getOrDefault("CLASS", 0);
        StringBuilder sb = new StringBuilder(classes + " classe(s) ; " + total + " type(s) Java au total (");
        sb.append(String.join(", ", byKind.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList())).append(").");
        return fact(sb.toString(), List.of(new ChatSource("FICHE", "Analyse Java", analysisId, null, null)));
    }

    private ChatResponse findings(long analysisId, boolean criticalOnly) {
        String filter = criticalOnly ? " AND severity = 'CRITICAL'" : "";
        Integer total = jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'SECURITY'" + filter,
                Integer.class, analysisId);
        if (total == null || total == 0) {
            String step = findSecurityStepStatus(analysisId);
            if (!"DONE".equals(step)) {
                return fact("Failles : non vérifié — l'étape « Scan sécurité » n'a pas abouti pour cette analyse.", List.of());
            }
            return fact("Aucune faille " + (criticalOnly ? "critique " : "") + "détectée dans cette analyse.", List.of());
        }
        List<Object[]> rows = jdbc.query("SELECT title, rule, severity, file_path, start_line FROM findings WHERE analysis_id = ? "
                + "AND category = 'SECURITY'" + filter
                + " ORDER BY CASE severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END, id LIMIT 30",
                (rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getObject(5)}, analysisId);
        String what = criticalOnly ? "Failles critiques" : "Failles de sécurité";
        StringBuilder sb = new StringBuilder(what + " (" + total + (rows.size() < total ? ", " + rows.size() + " affichées sur " + total : "") + ") :");
        List<ChatSource> src = new ArrayList<>();
        for (Object[] r : rows) {
            sb.append("\n- [").append(r[2]).append("] ").append(r[0]);
            if (r[3] != null) {
                sb.append(" (").append(r[3]).append(r[4] == null ? "" : ":" + r[4]).append(')');
            }
            src.add(new ChatSource("FINDING", (String) r[0], analysisId, (String) r[3], r[4] == null ? null : ((Number) r[4]).intValue(),
                    "SECURITY", null));
        }
        return fact(sb.toString(), src);
    }

    // ---------------------------------------------------------------- recherche

    private static String stem(String w) {
        return w.length() > 4 && w.endsWith("s") ? w.substring(0, w.length() - 1) : w;
    }

    /** Requête FTS5 : termes OR, sans mots vides, formes camelCase découpées, ponts FR -> EN ; null si aucun terme. */
    static String buildFtsQuery(String question) {
        Set<String> terms = new LinkedHashSet<>();
        Matcher idm = Pattern.compile("[\\p{L}_][\\p{L}0-9_]*").matcher(question == null ? "" : question);
        while (idm.find()) {
            String raw = idm.group();
            List<String> parts = ChatText.splitIdentifier(raw);
            if (!parts.isEmpty()) {
                parts.forEach(p -> addTerm(terms, p));
            }
            addTerm(terms, raw);
        }
        if (terms.isEmpty()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (String t : terms) {
            out.add(t.length() >= 4 ? "\"" + t + "\"*" : "\"" + t + "\"");
        }
        return String.join(" OR ", out);
    }

    private static void addTerm(Set<String> terms, String raw) {
        String w = ChatText.normalize(raw).replaceAll("[^a-z0-9_]", "");
        if (w.length() < 3 || STOPWORDS.contains(w)) {
            return;
        }
        String s = stem(w);
        terms.add(s);
        List<String> syn = SYNONYMS.get(s);
        if (syn != null) {
            syn.forEach(x -> terms.add(x.toLowerCase(Locale.ROOT)));
        }
    }

    /** Erreur SQL de la recherche (distincte de l'absence de résultat). */
    static class SearchException extends RuntimeException {
        SearchException(String m) {
            super(m);
        }
    }

    List<Candidate> search(String question, Long analysisId) {
        String fts = buildFtsQuery(question);
        if (fts == null) {
            return List.of();
        }
        String sql = "SELECT c.id, c.kind, c.label, c.file_path, c.start_line, c.end_line, c.content, c.analysis_id "
                + "FROM chat_fts JOIN chat_chunks c ON c.id = chat_fts.chunk_id WHERE chat_fts MATCH ? "
                + (analysisId != null ? "AND chat_fts.analysis_id = ? "
                        : "AND chat_fts.analysis_id IN (SELECT MAX(a.id) FROM analyses a "
                                + "JOIN repos r ON r.id = a.repo_id WHERE a.status = 'DONE' GROUP BY a.repo_id) ")
                + "ORDER BY bm25(chat_fts, 1.0, 3.0) LIMIT " + CANDIDATES;
        List<Candidate> cands;
        try {
            Object[] args = analysisId != null ? new Object[] {fts, analysisId} : new Object[] {fts};
            cands = jdbc.query(sql, (rs, i) -> new Candidate(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                    (Integer) rs.getObject(5), (Integer) rs.getObject(6), rs.getString(7), rs.getLong(8)), args);
        } catch (org.springframework.dao.DataAccessException e) {
            log.error("Recherche plein texte impossible : {}", e.getMessage());
            throw new SearchException(e.getMessage());
        }
        if (cands.size() > 1 && llm.embeddingsAvailable()) {
            cands = rerank(question, cands, analysisId);
        }
        return cands.size() > TOP_K ? new ArrayList<>(cands.subList(0, TOP_K)) : cands;
    }

    private List<Candidate> rerank(String question, List<Candidate> cands, Long analysisId) {
        try {
            float[] qv = llm.embed(question, new LlmCallContext(analysisId, "chat"));
            Map<Long, float[]> vecs = new LinkedHashMap<>();
            for (Candidate c : cands) {
                List<byte[]> b = jdbc.query("SELECT vector FROM chat_embeddings WHERE chunk_id = ?", (rs, i) -> rs.getBytes(1), c.id());
                if (!b.isEmpty() && b.get(0) != null) {
                    vecs.put(c.id(), ChatIndexStep.toFloats(b.get(0)));
                }
            }
            if (vecs.isEmpty()) {
                return cands;
            }
            Map<Candidate, Double> score = new LinkedHashMap<>();
            for (int i = 0; i < cands.size(); i++) {
                Candidate c = cands.get(i);
                double lexical = (double) (cands.size() - i) / cands.size();
                float[] v = vecs.get(c.id());
                score.put(c, v == null ? lexical : 0.5 * lexical + 0.5 * Math.max(0, cosine(qv, v)));
            }
            return score.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).map(Map.Entry::getKey).toList();
        } catch (Exception e) {
            log.warn("Rerank par embeddings ignoré : {}", e.getMessage());
            return cands;
        }
    }

    static double cosine(float[] a, float[] b) {
        int n = Math.min(a.length, b.length);
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < n; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    // ---------------------------------------------------------------- réponse

    private ChatResponse answerFromSearch(String question, Long analysisId) {
        List<Candidate> found;
        try {
            found = search(question, analysisId);
        } catch (SearchException e) {
            return new ChatResponse("Erreur de recherche : l'index n'a pas pu être interrogé.", "NOT_FOUND", List.of(), 0);
        }
        if (found.isEmpty()) {
            return notFound();
        }
        if (!llm.isConfigured()) {
            List<ChatSource> src = found.stream().limit(5).map(c -> toSource(c, null)).toList();
            return fact(NO_LLM_TEXT, src);
        }
        String system = """
                Tu es un assistant d'analyse de code. Réponds en français, uniquement à partir des extraits numérotés fournis, \
                sans rien inventer. Cite les extraits utilisés sous la forme [n]. \
                Renvoie un JSON {"answer": "...", "kind": "FACT|DEDUCTION|NOT_FOUND", "usedSources": [n, ...]}. \
                kind = FACT si un extrait le dit explicitement ; DEDUCTION si ta réponse est une interprétation ; \
                NOT_FOUND si les extraits ne permettent pas de répondre (dans ce cas usedSources est vide).""";
        String head = "Question : " + question + "\n\nExtraits :\n";
        int room = budget.inputBudget() - TokenBudget.estimate(system) - TokenBudget.estimate(head) - 200;
        StringBuilder ex = new StringBuilder();
        List<Candidate> sent = new ArrayList<>();
        for (Candidate c : found) {
            String loc = SecretMasker.maskInText(c.filePath() != null ? c.filePath() + (c.start() != null ? ":" + c.start() + "-" + c.end() : "") : "fiche " + c.label());
            String text = c.content().length() > EXCERPT_CHARS ? c.content().substring(0, EXCERPT_CHARS) : c.content();
            String block = "[" + (sent.size() + 1) + "] (" + c.kind() + ") " + loc + "\n" + SecretMasker.maskInText(text, "CODE".equals(c.kind()) ? c.filePath() : null) + "\n\n";
            if (TokenBudget.estimate(block) > room) {
                break;
            }
            room -= TokenBudget.estimate(block);
            ex.append(block);
            sent.add(c);
        }
        if (sent.isEmpty()) {
            return notFound();
        }
        ChatAnswer a;
        try {
            a = llm.chatJson(List.of(ChatMessage.system(system), ChatMessage.user(head + ex)), ChatAnswer.class,
                    new LlmCallContext(analysisId, "chat"));
        } catch (com.neosoft.neoanalyzer.llm.LlmException e) {
            return new ChatResponse("Le modèle n'a pas pu répondre : " + SecretMasker.maskInText(String.valueOf(e.getMessage())),
                    "NOT_FOUND", sent.stream().map(c -> toSource(c, null)).toList(), 0);
        }
        List<ChatSource> used = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();
        for (Integer i : a.usedSources()) {
            if (i != null && i >= 1 && i <= sent.size() && seen.add(i)) {
                used.add(toSource(sent.get(i - 1), i));
            }
        }
        if (used.isEmpty() || "NOT_FOUND".equals(a.kind())) {
            return notFound();
        }
        // Toute réponse rédigée par le modèle est présentée comme une déduction de l'IA, même si un extrait la soutient.
        return new ChatResponse(a.answer(), "DEDUCTION", used, 0);
    }

    /** ChatSource d'un candidat avec la catégorie de constat résolue (QUALITY/SECURITY) pour un FINDING. */
    private ChatSource toSource(Candidate c, Integer excerptNumber) {
        return new ChatSource(c.kind(), c.label(), c.analysisId(), c.filePath(), c.start(), resolveFindingCategory(c), excerptNumber);
    }

    /** Catégorie du constat correspondant à un chunk FINDING (QUALITY ou SECURITY), null sinon. */
    private String resolveFindingCategory(Candidate c) {
        if (!"FINDING".equals(c.kind())) {
            return null;
        }
        List<String> cat = jdbc.query("SELECT category FROM findings WHERE analysis_id = ? AND file_path IS ? AND start_line IS ? LIMIT 1",
                (rs, i) -> rs.getString(1), c.analysisId(), c.filePath(), c.start());
        return cat.isEmpty() ? null : cat.get(0);
    }
}
