package de.papplic.ccr.incidents;

import java.util.List;
import java.util.UUID;

/** Stored incident data that {@link IncidentForwarder} sends on to ai-learning and SpecLab. */
record PersistedIncident(
        UUID recordId,
        String incidentId,
        String severity,
        String serviceName,
        String releaseId,
        String summary,
        String ursache,
        List<String> lehren,
        String explicitSpecRef) {}
