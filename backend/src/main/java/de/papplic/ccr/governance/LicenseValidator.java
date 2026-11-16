package de.papplic.ccr.governance;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

@Component
public class LicenseValidator {

    public static final Set<String> ALLOWED_LICENSES = Set.of(
            "MIT", "APACHE-2.0", "APACHE 2.0", "APACHE-2", "APACHE2",
            "BSD-2-CLAUSE", "BSD-3-CLAUSE", "BSD", "ISC", "0BSD",
            "CC0-1.0", "CC0", "UNLICENSE", "BSD-4-CLAUSE"
    );

    public static final Set<String> COPYLEFT_LICENSES = Set.of(
            "GPL", "GPL-1.0", "GPL-2.0", "GPL-3.0", "GPLV2", "GPLV3",
            "GPL-2.0-ONLY", "GPL-2.0-OR-LATER", "GPL-3.0-ONLY", "GPL-3.0-OR-LATER",
            "AGPL", "AGPL-1.0", "AGPL-3.0", "AGPLV3", "AGPL-3.0-ONLY", "AGPL-3.0-OR-LATER",
            "LGPL", "LGPL-2.0", "LGPL-2.1", "LGPL-3.0", "LGPL-2.1-ONLY", "LGPL-2.1-OR-LATER",
            "LGPL-3.0-ONLY", "LGPL-3.0-OR-LATER", "SSPL", "EUPL", "EUPL-1.2"
    );

    public boolean isAllowed(String license) {
        if (license == null || license.isBlank()) return false;
        return ALLOWED_LICENSES.contains(normalize(license));
    }

    public boolean isCopyleft(String license) {
        if (license == null || license.isBlank()) return false;
        String normalized = normalize(license);
        if (COPYLEFT_LICENSES.contains(normalized)) return true;
        return normalized.startsWith("GPL") || normalized.startsWith("AGPL") || normalized.startsWith("LGPL")
                || normalized.contains("GENERAL PUBLIC LICENSE") || normalized.contains("AFFERO");
    }

    public String normalize(String license) {
        return license.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
