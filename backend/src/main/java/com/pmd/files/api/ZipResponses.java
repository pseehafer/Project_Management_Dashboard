package com.pmd.files.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;

import com.pmd.files.ExportService;
import com.pmd.files.ExportService.ExportPlan;

import jakarta.servlet.http.HttpServletResponse;

/** Writes an export plan to the HTTP response as a .zip download. */
final class ZipResponses {

    private ZipResponses() {
    }

    static void send(ExportService export, ExportPlan plan, HttpServletResponse response) throws IOException {
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(plan.zipName(), StandardCharsets.UTF_8).build().toString());
        export.writeZip(plan, response.getOutputStream());
    }
}
