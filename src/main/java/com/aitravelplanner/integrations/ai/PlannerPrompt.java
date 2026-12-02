package com.aitravelplanner.integrations.ai;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Prompt có version đọc từ {@code prompts/} (rule 07): phần sau front-matter là chỉ dẫn hệ thống. */
record PlannerPrompt(String version, String instruction) {

    private static final Pattern FILE = Pattern.compile("\\A---\\R(.*?)\\R---\\R(.*)\\z", Pattern.DOTALL);
    private static final Pattern VERSION = Pattern.compile("(?m)^version:\\s*(\\S+)\\s*$");

    static PlannerPrompt load(String path) {
        String text;
        try {
            text = new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("prompt not readable: " + path, e);
        }
        Matcher file = FILE.matcher(text);
        if (!file.matches()) {
            throw new IllegalStateException("prompt has no front-matter: " + path);
        }
        Matcher version = VERSION.matcher(file.group(1));
        if (!version.find()) {
            throw new IllegalStateException("prompt has no version: " + path);
        }
        return new PlannerPrompt(version.group(1), file.group(2).strip());
    }
}
