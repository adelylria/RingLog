package com.adelylria.ringlog.report;

public final class RecordReportException extends Exception {

    public enum Stage {
        PREPARE_DESTINATION, WRITE, VALIDATE, PUBLISH
    }

    private final Stage stage;

    public RecordReportException(String message) {
        this(message, null);
    }

    public RecordReportException(String message, Throwable cause) {
        this(message, cause, null);
    }

    public RecordReportException(String message, Throwable cause, Stage stage) {
        super(message, cause);
        this.stage = stage;
    }

    /** The file operation that failed, when choosing another destination is possible. */
    public Stage stage() {
        return stage;
    }
}
