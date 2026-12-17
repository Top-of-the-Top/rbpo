package vedu.architecture;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

class ModuleBoundaryTest {
  @Test
  void productionImportsFollowPortsAndAdaptersAndDoNotCreateModuleCycles() throws IOException {
    var violations = new TreeSet<String>();
    var dependencies = new TreeMap<String, Set<String>>();
    var compiler = ToolProvider.getSystemJavaCompiler();
    try (var files = compiler.getStandardFileManager(null, null, null)) {
      for (String project : List.of("api", "worker", "shared")) {
        try (var tree = Files.walk(Path.of("..", project, "src", "main", "java"))) {
          var sources = tree.filter(p -> p.toString().endsWith(".java")).toList();
          assertFalse(sources.isEmpty(), project);
          var task = (JavacTask) compiler.getTask(null, files, null, List.of("-proc:none"), null,
              files.getJavaFileObjectsFromPaths(sources));
          for (var unit : task.parse()) {
            String pkg = unit.getPackageName().toString();
            for (var imported : unit.getImports()) {
              String target = imported.getQualifiedIdentifier().toString();
              if (!allowed(project, pkg, target)) {
                violations.add(Path.of(unit.getSourceFile().toUri()).getFileName() + " → " + target);
              }
              if (project.equals("api") && business(pkg) && business(target) && !module(pkg).equals(module(target))) {
                dependencies.computeIfAbsent(module(pkg), key -> new TreeSet<>()).add(module(target));
              }
            }
          }
        }
      }
    }
    while (dependencies.entrySet().removeIf(entry -> Collections.disjoint(entry.getValue(), dependencies.keySet()))) {}
    assertAll(
        () -> assertTrue(violations.isEmpty(), () -> "Forbidden imports: " + violations),
        () -> assertTrue(dependencies.isEmpty(), () -> "Cyclic module dependencies: " + dependencies));
  }

  private static boolean allowed(String project, String source, String target) {
    if (target.startsWith("java.") && !target.startsWith("java.sql.")) return true;
    if (source.startsWith("vedu.shared.broker.api")) return target.startsWith("vedu.shared.broker.api.");
    if (project.equals("shared")) return !target.startsWith("vedu.") || target.startsWith("vedu.shared.");
    if (project.equals("worker")) {
      return !target.startsWith("vedu.") || target.startsWith("vedu.notifications.")
          || target.startsWith("vedu.shared.broker.api.");
    }
    boolean domain = layer(source, "domain");
    boolean core = domain || layer(source, "application");
    if (!target.startsWith("vedu.")) return !core;
    if (domain) return target.startsWith(module(source) + ".domain.");
    if (business(target)) {
      if (!module(source).equals(module(target))) return layer(target, "application");
      return !core || layer(target, "application") || layer(target, "domain");
    }
    return !core && (target.startsWith("vedu.infrastructure.") || target.startsWith("vedu.shared.broker.api."));
  }

  private static boolean business(String name) {
    return name.matches("vedu\\.(auth|user|teams|tasks)\\..*");
  }

  private static boolean layer(String name, String layer) {
    return (name + ".").startsWith(module(name) + "." + layer + ".");
  }

  private static String module(String name) {
    int separator = name.indexOf('.', "vedu.".length());
    return separator == -1 ? name : name.substring(0, separator);
  }
}
