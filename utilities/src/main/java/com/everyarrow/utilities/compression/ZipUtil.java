/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.compression;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.Set;

public class ZipUtil {
    private static final int FILE_BUFFER_SIZE = 256 * 1024;
    private static final int COPY_BUFFER_SIZE = 8192;
    private static final int MAX_ENTRIES = 10_000;

    /**
     * Extracts up to 10,000 entries from a trusted ZIP without a fixed output quota.
     * Use the bounded overload for untrusted input to limit disk consumption.
     *
     * @param zipFile the ZIP file to extract
     * @param selectiveFilesToUnzip exact entry names, or null for all entries
     * @return list of extracted File objects (only files, not directories)
     * @throws IOException if an I/O error occurs during extraction
     */
    public static List<File> unzip(File zipFile, Set<String> selectiveFilesToUnzip) throws IOException {
        return unzip(zipFile, selectiveFilesToUnzip, MAX_ENTRIES, Long.MAX_VALUE);
    }

    /**
     * Limits all entries visited and the cumulative bytes written for selected files.
     * Both limits must be positive. A failure can leave partial output on disk.
     */
    public static List<File> unzip(
            File zipFile,
            Set<String> selectiveFilesToUnzip,
            int maxEntries,
            long maxUncompressedBytes) throws IOException {
        if (zipFile == null) {
            throw new IllegalArgumentException("zipFile is required.");
        }
        if (maxEntries <= 0 || maxUncompressedBytes <= 0) {
            throw new IllegalArgumentException("ZIP extraction limits must be positive.");
        }

        // Create a destination directory using the ZIP file name (without extension)
        File destDir = new File(zipFile.getParent(), removeExtension(zipFile.getName()));
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Could not create destination directory: " + destDir);
        }
        
        List<File> extractedFiles = new ArrayList<>();

        // Try-with-resources to ensure streams are closed
        try (InputStream fis = new BufferedInputStream(new FileInputStream(zipFile), FILE_BUFFER_SIZE);
             ZipInputStream zis = new ZipInputStream(fis)) {

            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            ZipEntry entry;
            int entryCount = 0;
            long totalUncompressedBytes = 0;
            while ((entry = zis.getNextEntry()) != null) {
                try {
                    if (++entryCount > maxEntries) {
                        throw new IOException("ZIP archive exceeds the maximum supported entry count.");
                    }
                    if (!shouldExtract(entry, selectiveFilesToUnzip)) {
                        continue;
                    }

                    // Create a safe file reference for this entry
                    File newFile = createFile(destDir, entry);

                    if (entry.isDirectory()) {
                        // If the entry is a directory, create it (if needed) and continue.
                        if (!newFile.exists() && !newFile.mkdirs()) {
                            throw new IOException("Failed to create directory: " + newFile);
                        }
                    } else {
                        // Ensure parent directories exist
                        File parent = newFile.getParentFile();
                        if (!parent.exists() && !parent.mkdirs()) {
                            throw new IOException("Failed to create directory: " + parent);
                        }

                        // Write the file contents
                        try (BufferedOutputStream fos = new BufferedOutputStream(
                                new FileOutputStream(newFile), FILE_BUFFER_SIZE)) {
                            int len;
                            while ((len = zis.read(buffer)) != -1) {
                                if (len > maxUncompressedBytes - totalUncompressedBytes) {
                                    throw new IOException("ZIP archive exceeds the maximum supported uncompressed size.");
                                }
                                fos.write(buffer, 0, len);
                                totalUncompressedBytes += len;
                            }
                        }
                        // Add the file to our list of extracted files
                        extractedFiles.add(newFile);
                    }
                } finally {
                    zis.closeEntry();
                }
            }
        }
        return extractedFiles;
    }

    private static boolean shouldExtract(ZipEntry entry, Set<String> selectiveFilesToUnzip) {
        return selectiveFilesToUnzip == null || selectiveFilesToUnzip.contains(entry.getName());
    }

    /**
     * Creates a new File for the given ZIP entry inside the destination directory.
     * This method ensures that the resulting file path is secure (i.e., avoids Zip Slip).
     *
     * @param destinationDir the destination directory where files should be extracted
     * @param zipEntry the current ZIP entry
     * @return the new File object
     * @throws IOException if the file path is invalid or outside the destination directory
     */
    private static File createFile(File destinationDir, ZipEntry zipEntry) throws IOException {
        File destFile = new File(destinationDir, zipEntry.getName());
        
        // Prevent Zip Slip by checking canonical paths
        String destDirPath = destinationDir.getCanonicalPath();
        String destFilePath = destFile.getCanonicalPath();
        if (!destFilePath.startsWith(destDirPath + File.separator)) {
            throw new IOException("Entry is outside the target dir: " + zipEntry.getName());
        }
        return destFile;
    }

    /**
     * Removes the extension from a filename.
     *
     * @param filename the filename to process
     * @return filename without its extension
     */
    private static String removeExtension(String filename) {
        int pos = filename.lastIndexOf(".");
        if (pos > 0) {
            return filename.substring(0, pos);
        }
        return filename;
    }
}
