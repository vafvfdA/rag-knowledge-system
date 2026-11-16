package com.yizhaoqi.smartpai.service.parse;

/** Explicit document ownership follows synchronous work and authenticated OCR callbacks. */
public final class DocumentWorkContext {
    public record Work(String owner, String payer, String md5) { }
    private static final ThreadLocal<Work> CURRENT = new ThreadLocal<>();
    public static Work current() { return CURRENT.get(); }
    public static Scope open(String owner, String payer, String md5) { return open(new Work(owner, payer, md5)); }
    public static Scope open(Work work) {
        Work previous = CURRENT.get(); CURRENT.set(work);
        return () -> { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); };
    }
    public interface Scope extends AutoCloseable { @Override void close(); }
    private DocumentWorkContext() { }
}
