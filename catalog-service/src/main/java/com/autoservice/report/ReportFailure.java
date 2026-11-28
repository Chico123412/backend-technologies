package com.autoservice.report;

public class ReportFailure extends RuntimeException {
    public ReportFailure(Throwable cause) { super("Не вдалося сформувати PDF-документ", cause); }
}
