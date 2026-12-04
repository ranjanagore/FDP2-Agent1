import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Puts the buggy BankAccount.java back, so you can run the agent demo again.
 * Works on Windows, macOS and Linux:   java Reset.java
 */
public class Reset {
    public static void main(String[] args) throws Exception {
        Path workspace = Path.of("workspace");
        if (Files.isDirectory(workspace)) {
            try (var files = Files.walk(workspace)) {
                for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList())
                    if (!p.equals(workspace)) Files.delete(p);
            }
        }
        Files.createDirectories(workspace);
        Files.copy(Path.of(".original/BankAccount.java"), workspace.resolve("BankAccount.java"),
                StandardCopyOption.REPLACE_EXISTING);
        System.out.println("Workspace reset: workspace/BankAccount.java has its 2 bugs again.");
    }
}
