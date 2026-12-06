package taskmgr.cli;

/**
 * The version of the application: the {@code Implementation-Version} the jar manifest carries,
 * {@code dev} when the classes run outside a jar.
 */
final class Version {

    private Version() {
    }

    /** The version. */
    static String current() {
        final String version = Version.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? "dev" : version;
    }

    /** {@code task-manager} and its version on one line. */
    static String line() {
        return "task-manager " + current();
    }
}
