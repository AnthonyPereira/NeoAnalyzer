package com.neosoft.poc.github;

public record GithubRepo(String fullName, String name, boolean isPrivate, String defaultBranch, String language,
                         Integer sizeKb, String pushedAt, String htmlUrl, String cloneUrl, String description) {
}
