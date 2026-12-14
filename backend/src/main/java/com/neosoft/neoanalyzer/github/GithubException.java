package com.neosoft.neoanalyzer.github;

/** Erreur GitHub avec le code HTTP à renvoyer et un message en français. */
public class GithubException extends RuntimeException {
    private final int status;

    public GithubException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
