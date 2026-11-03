package cn.cxits.amenhancer;

/** Network concurrency, not UI threads or permission to share mutable host objects.
 * One screen can progress independently while each source retains a single owner.
 * Main and supplemental foreground calls share the same actual transport budget.
 */
final class ContentLanguageConcurrency {
    // Experimental 32-way data-reader profile. Each resource/document lane can
    // admit 32 simultaneous owners; a separate bounded network budget still
    // enforces actual completion before a transport lease can be released.
    static final int MIN_PARALLEL_READS=32;
    static final int VISIBLE_RESOURCES=MIN_PARALLEL_READS;
    // Two independent 32-owner foreground groups may overlap without making
    // cancellation or a timed-out future release an in-flight HTTP permit.
    static final int VISIBLE_TRANSPORTS=64;
    static final int VISIBLE_SUPPLEMENT_LANES=MIN_PARALLEL_READS;
    static final int VISIBLE_SUPPLEMENT_LIMIT=128;
    static final int AUTOMATIC_LIBRARY_LANES=MIN_PARALLEL_READS;
    static final int DOCUMENT_THREADS=MIN_PARALLEL_READS;
    static final int DOCUMENT_QUEUE=128;
    static final int RELATED_THREADS=MIN_PARALLEL_READS;
    static final int RELATED_QUEUE=128;
    static final int BACKGROUND_DOCUMENT_THREADS=MIN_PARALLEL_READS;
    static final int BACKGROUND_DOCUMENT_QUEUE=128;
    static final int BACKGROUND_RELATED_THREADS=MIN_PARALLEL_READS;
    static final int BACKGROUND_RELATED_QUEUE=128;
    static final int MAINTENANCE_RELATED_THREADS=MIN_PARALLEL_READS;
    static final int MAINTENANCE_RELATED_QUEUE=128;
    static final int MAINTENANCE_DOCUMENT_THREADS=MIN_PARALLEL_READS;
    static final int MAINTENANCE_DOCUMENT_QUEUE=128;
    static final int SHARED_READS=256;
    private ContentLanguageConcurrency(){}
}
