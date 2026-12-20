import java.nio.file.Path;

/** Keeps the existing JDK 17 single-source command using the same importer as Android. */
public final class ExtractUpdate {
    public static void main(String[] args) throws Exception {
        if(args.length!=3) throw new IllegalArgumentException("Expected update.nsp, local key directory, output directory");
        Path here=Path.of(System.getProperty("jdk.launcher.sourcefile")).toAbsolutePath().getParent();
        Path importer=here.resolve("../app/src/main/java/org/megamix/launcher/UpdateExeFs.java").normalize();
        String java=ProcessHandle.current().info().command().orElseThrow();
        System.exit(new ProcessBuilder(java,importer.toString(),args[0],args[1],args[2]).inheritIO().start().waitFor());
    }
}