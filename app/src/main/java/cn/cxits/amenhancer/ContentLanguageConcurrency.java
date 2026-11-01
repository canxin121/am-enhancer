package cn.cxits.amenhancer;

/** Network concurrency, not UI threads or permission to share mutable host objects.
 * One screen can progress independently while each source retains a single owner.
 * Main and supplemental foreground calls share the same actual transport budget.
 */
final class ContentLanguageConcurrency {
    static final int VISIBLE_RESOURCES=16;
    static final int VISIBLE_TRANSPORTS=32;
    static final int DOCUMENT_THREADS=16;
    static final int DOCUMENT_QUEUE=64;
    static final int RELATED_THREADS=16;
    static final int RELATED_QUEUE=64;
    static final int BACKGROUND_DOCUMENT_THREADS=4;
    static final int MAINTENANCE_RELATED_THREADS=16;
    static final int MAINTENANCE_RELATED_QUEUE=32;
    static final int MAINTENANCE_DOCUMENT_THREADS=8;
    static final int MAINTENANCE_DOCUMENT_QUEUE=16;
    static final int SHARED_READS=256;
    private ContentLanguageConcurrency(){}
}
