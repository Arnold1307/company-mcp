package de.papplic.ccr.discover;

import de.papplic.ccr.common.BadInputException;

import java.util.Arrays;
import java.util.regex.Pattern;

public final class RepoPathValidator {

    private static final Pattern FULL_NAME = Pattern.compile("[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)+");

    private RepoPathValidator() {}

    public static String requireSafeFullName(String fullName) {
        if (fullName == null || !FULL_NAME.matcher(fullName).matches() || fullName.contains("..")) {
            throw new BadInputException("Ungültiger Repository-Name: " + fullName);
        }
        return fullName;
    }

    public static String requireSafeRepoPath(String path) {
        if (path == null || path.isBlank()
                || path.startsWith("/")
                || path.contains("\\")
                || path.chars().anyMatch(Character::isISOControl)
                || Arrays.asList(path.split("/")).contains("..")) {
            throw new BadInputException("Ungültiger Dateipfad: " + path);
        }
        return path;
    }
}
