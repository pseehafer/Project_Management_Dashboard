package com.pmd.files;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Filesystem settings from application.properties ({@code app.files.*}).
 *
 * @param storageRoot       folder on the server that holds uploaded bytes
 * @param maxFolderDepth    deepest allowed folder (the project root is depth 0)
 * @param allowedExtensions upload types the server accepts, e.g. pdf, java, png
 */
@ConfigurationProperties(prefix = "app.files")
public record FilesProperties(
        @DefaultValue("./storage") Path storageRoot,
        @DefaultValue("10") int maxFolderDepth,
        @DefaultValue("pdf,txt") Set<String> allowedExtensions) {

    public FilesProperties {
        allowedExtensions = allowedExtensions.stream()
                .map(ext -> ext.trim().toLowerCase(Locale.ROOT))
                .filter(ext -> !ext.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** True if the file name's extension is on the allowed list (TC-07). */
    public boolean isAllowed(String fileName) {
        return allowedExtensions.contains(NameRules.extension(fileName));
    }
}
