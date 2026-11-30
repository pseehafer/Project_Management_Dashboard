package com.pmd.files;

import java.io.InputStream;

/** A file ready to stream to the browser. The controller closes {@code content}. */
public record FileDownload(String name, long sizeBytes, InputStream content) {
}
