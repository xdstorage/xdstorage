package taskboard.core;

/**
 * The one unchecked exception the application reports: every refusal — a bad value, a missing
 * object, a conflict, a locked folder, a storage failure — is one of the nested types and carries
 * the code the JSON envelope prints and the exit status the CLI returns.
 * <p>
 * The contract: an application-level refusal ({@link Validation}, {@link NotFound},
 * {@link Conflict}) is raised BEFORE anything was written in the transaction, so nothing needs to
 * be undone; {@link InUse} and {@link Storage} come from the storage.
 */
public class AppException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * The code of an error: {@code error.code} in the JSON envelope, and the exit status behind it.
     */
    public enum Code {
        /** A command, an option or a JSON field was used wrongly. */
        USAGE(1, "a command, an option or a JSON field was used wrongly"),
        /** A value is missing, blank or out of range. */
        VALIDATION(1, "a value is missing, blank or out of range"),
        /** No task, project or tag has this id or name. */
        NOT_FOUND(2, "no task, project or tag has this id or name"),
        /** A rule refuses the change: a name is in use, a project still holds tasks. */
        CONFLICT(3, "a rule refuses the change: a name is in use, a project still holds tasks"),
        /** The data folder is open in another process. */
        IN_USE(3, "the data folder is open in another process — one writer at a time"),
        /** The storage failed. */
        STORAGE(4, "the storage failed");

        private final int exitStatus;
        private final String meaning;

        Code(final int exitStatus, final String meaning) {
            this.exitStatus = exitStatus;
            this.meaning = meaning;
        }

        /** The exit status the CLI returns for this code. */
        public int exitStatus() {
            return exitStatus;
        }

        /** What the code says, in one sentence — {@code schema} prints it. */
        public String meaning() {
            return meaning;
        }
    }

    private final Code code;

    protected AppException(final Code code, final String message) {
        super(message);
        this.code = code;
    }

    protected AppException(final Code code, final String message, final Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }

    /** The exit status the CLI returns for this error. */
    public int exitCode() {
        return code.exitStatus;
    }

    /** A command, option or JSON field was used wrongly. */
    public static final class Usage extends AppException {
        private static final long serialVersionUID = 1L;

        public Usage(final String message) {
            super(Code.USAGE, message);
        }
    }

    /** A value is missing, blank or out of range. */
    public static final class Validation extends AppException {
        private static final long serialVersionUID = 1L;

        public Validation(final String message) {
            super(Code.VALIDATION, message);
        }
    }

    /** No task, project or tag has this id or name. */
    public static final class NotFound extends AppException {
        private static final long serialVersionUID = 1L;

        public NotFound(final String message) {
            super(Code.NOT_FOUND, message);
        }
    }

    /** A rule refuses the change. */
    public static final class Conflict extends AppException {
        private static final long serialVersionUID = 1L;

        public Conflict(final String message) {
            super(Code.CONFLICT, message);
        }

        public Conflict(final String message, final Throwable cause) {
            super(Code.CONFLICT, message, cause);
        }
    }

    /** The data folder is already open elsewhere — one writer at a time. */
    public static final class InUse extends AppException {
        private static final long serialVersionUID = 1L;

        public InUse(final String message) {
            super(Code.IN_USE, message);
        }

        public InUse(final String message, final Throwable cause) {
            super(Code.IN_USE, message, cause);
        }
    }

    /** The storage failed, or stays closed after a failure. */
    public static final class Storage extends AppException {
        private static final long serialVersionUID = 1L;

        public Storage(final String message) {
            super(Code.STORAGE, message);
        }

        public Storage(final String message, final Throwable cause) {
            super(Code.STORAGE, message, cause);
        }
    }
}
