package de.papplic.ccr.common;

import java.util.regex.Pattern;

public record SkillName(String value) {

    private static final Pattern P = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    public static boolean isValid(String raw) {
        return raw != null && raw.length() <= 64 && P.matcher(raw).matches();
    }

    public static SkillName of(String raw) {
        if (!isValid(raw)) {
            throw new BadInputException("INVALID_SKILL_NAME",
                    "Der Skill-Name muss aus Kleinbuchstaben, Ziffern und einzelnen Bindestrichen bestehen (max. 64 Zeichen), z. B. secure-spring-endpoints.");
        }
        return new SkillName(raw);
    }

    @Override
    public String toString() { return value; }
}
