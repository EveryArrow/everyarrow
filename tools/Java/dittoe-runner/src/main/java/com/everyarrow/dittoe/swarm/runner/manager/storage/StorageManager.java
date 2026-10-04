package com.everyarrow.dittoe.swarm.runner.manager.storage;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

public interface StorageManager {
    /**
     * Updates the file name by appending the current date and time in a human-readable format.
     *
     * @param fileName Original file name with extension.
     * @return Updated file name with date-time stamp appended before the extension.
     */
    static String getUpdatedFileName(String fileName) {
        // Extract the extension and the name without extension.
        int dotIndex = fileName.lastIndexOf(".");
        String extension = (dotIndex > 0) ? fileName.substring(dotIndex) : "";
        String fileNameWithoutExtension = (dotIndex > 0) ? fileName.substring(0, dotIndex) : fileName;

        // Format the current date and time.
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");
        String dateTime = LocalDateTime.now().format(formatter);

        // Return the new file name with date-time and extension.
        return fileNameWithoutExtension + "-" + dateTime + extension;
    }

    void uploadFiles(Map<String, String> files);
}
