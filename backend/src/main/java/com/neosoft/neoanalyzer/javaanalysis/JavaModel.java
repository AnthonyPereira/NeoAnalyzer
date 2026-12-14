package com.neosoft.neoanalyzer.javaanalysis;

import java.util.List;

/** Résultat en mémoire du parsing Java (avant écriture en base). */
public final class JavaModel {
    private JavaModel() {
    }

    public record Member(String kind, String name, String signature, String typeName, String visibility,
                         boolean isStatic, List<String> annotations, int startLine, int endLine, int complexity) {
    }

    public record Type(String fqn, String pkg, String name, String kind, String filePath, int startLine, int endLine,
                       List<String> annotations, String extendsFqn, List<String> implementsList, String layer,
                       List<Member> members) {
    }

    public record Dep(String from, String to, String kind) {
    }

    public record Endpoint(String method, String path, String controller, String handler, String file, int line) {
    }

    public record Call(String callerFqn, String callerMethod, String calleeFqn, String calleeMethod, String file,
                       int line, boolean resolved) {
    }

    public record ParseError(String file, String message) {
    }

    public record Output(List<Type> types, List<Dep> deps, List<Endpoint> endpoints, List<Call> calls,
                         List<ParseError> errors) {
    }
}
