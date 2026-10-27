package de.papplic.ccr.portal.dto;

import java.util.List;
import java.util.UUID;

public record BundleImportResult(boolean imported, boolean dryRun, UUID itemId, List<String> conflicts) {}
