package de.papplic.ccr.common;

public final class SkillEnums {
    private SkillEnums() {}

    public enum SkillStatus { DRAFT, IN_REVIEW, ACTIVE, DEPRECATED, ARCHIVED, PUBLISHED }

    public enum VersionState { DRAFT, PUBLISHED, REVOKED }

    public enum ChangeKind { MAJOR, MINOR, PATCH, NONE, DOWNGRADE }
}
