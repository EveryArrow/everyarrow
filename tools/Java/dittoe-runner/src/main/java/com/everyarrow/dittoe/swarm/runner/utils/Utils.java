package com.everyarrow.dittoe.swarm.runner.utils;

import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

public class Utils {
    private static final Logger logger = LoggerFactory.getLogger(Utils.class);
    private static final Gson gsonInstance = new Gson();

    private Utils() {
    }

    public static Gson getGsonInstance() {
        return gsonInstance;
    }

    public static void shutDownInstance() throws IOException, InterruptedException {
        runRequiredCommand("sync", "sudo", "sync");
        runRequiredCommand("shutdown", "sudo", "shutdown", "-h", "now");
        logger.info("Host shutdown initiated successfully");
    }

    private static void runRequiredCommand(String description, String... command)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).start();
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IOException(description + " command exited with code " + exitCode);
        }
    }
}
