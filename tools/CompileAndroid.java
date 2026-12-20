import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.tools.ToolProvider;

/** Compile a standalone Android source set with the project's JDK and SDK. */
public class CompileAndroid {
    public static void main(String[] args) throws Exception {
        var compiler=ToolProvider.getSystemJavaCompiler();
        var files=compiler.getStandardFileManager(null,null,java.nio.charset.StandardCharsets.UTF_8);
        var sources=new ArrayList<File>();
        for(int i=2;i<args.length;i++) sources.add(new File(args[i]));
        var options=List.of("-encoding","UTF-8","-source","8","-target","8","-classpath",args[0],"-d",args[1]);
        boolean ok=compiler.getTask(null,files,null,options,null,files.getJavaFileObjectsFromFiles(sources)).call();
        files.flush();
        // This one-shot compiler exits here. Windows can deny the JDK's close-time
        // canonicalization of a read-only SDK JAR even after a successful compilation.
        try { files.close(); } catch(java.nio.file.AccessDeniedException ignored) { }
        if(!ok) System.exit(1);
    }
}
