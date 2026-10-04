package com.everyarrow.dittoe.swarm.runner.handler;

/** Retains the most recent diagnostic characters while the full stream is logged. */
final class BoundedDiagnosticTail {
    private final int maximumCharacters;
    private final StringBuilder tail = new StringBuilder();

    BoundedDiagnosticTail(int maximumCharacters) {
        if (maximumCharacters < 1) {
            throw new IllegalArgumentException("maximumCharacters must be positive");
        }
        this.maximumCharacters = maximumCharacters;
    }

    synchronized void appendLine(String line) {
        tail.append(line).append(System.lineSeparator());
        int excess = tail.length() - maximumCharacters;
        if (excess > 0) {
            tail.delete(0, excess);
        }
    }

    synchronized String value() {
        return tail.toString();
    }
}
