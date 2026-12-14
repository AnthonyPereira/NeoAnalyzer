package com.neosoft.neoanalyzer.settings;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.gitlab.GitlabClient;
import com.neosoft.neoanalyzer.ingest.AnalysisRepository;
import com.neosoft.neoanalyzer.ingest.Cloner;
import com.neosoft.neoanalyzer.ingest.RepoRepository;
import com.neosoft.neoanalyzer.ingest.RepoSyncService;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import com.neosoft.neoanalyzer.pipeline.PipelineService;

/**
 * I25 : les dépôts à relancer après un changement de configuration du modèle ne le sont
 * que si la demande le demande explicitement (startAnalyses).
 */
@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
class SettingsRestartTest {

    @Mock Environment env;
    @Mock GithubClient github;
    @Mock GitlabClient gitlab;
    @Mock Cloner cloner;
    @Mock LlmClient llm;
    @Mock TokenBudget budget;
    @Mock EnvFile envFile;
    @Mock AnalysisRepository analyses;
    @Mock RepoSyncService syncService;
    @Mock RepoRepository repos;
    @Mock PipelineService pipeline;

    private SettingsService service() {
        when(env.getProperty(anyString())).thenReturn(null);
        return new SettingsService(env, github, gitlab, cloner, llm, budget, envFile, analyses, syncService,
                repos, pipeline);
    }

    private SettingsService.UpdateRequest request(Boolean startAnalyses) {
        return new SettingsService.UpdateRequest(null, null, null, "standard", null, null, null, null, null,
                null, null, null, null, null, null, startAnalyses);
    }

    private void givenRepoNeedingRestart() {
        when(analyses.findRepoIdsNeedingRestart()).thenReturn(List.of(7L));
        when(repos.findById(7L)).thenReturn(Map.of("id", 7L, "full_name", "test/x", "name", "x"));
        when(repos.findAll()).thenReturn(List.of());
        when(pipeline.startAnalysis(7L, false)).thenReturn(new PipelineService.StartResult(Map.of(), false));
    }

    @Test
    void restartsNeedingReposOnlyWhenAsked() {
        givenRepoNeedingRestart();
        service().apply(request(Boolean.TRUE));
        verify(pipeline).startAnalysis(7L, false);
    }

    @Test
    void doesNotRestartNeedingReposWithoutExplicitRequest() {
        givenRepoNeedingRestart();
        service().apply(request(null));
        verify(pipeline, org.mockito.Mockito.never()).startAnalysis(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyBoolean());
    }
}
