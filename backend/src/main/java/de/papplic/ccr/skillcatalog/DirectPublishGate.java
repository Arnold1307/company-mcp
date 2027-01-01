package de.papplic.ccr.skillcatalog;

import java.util.Map;

/**
 * Skills in a personal scope reach the catalog without a submission and skip the quality pipeline. This gate applies the pipeline's
 * blocking security findings (secrets, hidden Unicode, destructive commands) to them as well.
 */
public interface DirectPublishGate {

    /** Throws if the files contain a finding that would block a submission. */
    void requireNoBlockingFindings(Map<String, String> files);
}
