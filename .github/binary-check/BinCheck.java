import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.FieldRefEntry;
import java.lang.classfile.constantpool.InterfaceMethodRefEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Binary compatibility check: every class, method and field the plugin's own classes refer to in the server's API
 * (org.bukkit, io.papermc, net.kyori, ...) must exist in a given API classpath. Compiling against one Paper version
 * does not prove this for the others - a removed method or a class that became an interface compiles fine and fails at
 * runtime on the other version.
 *
 * <p>Usage: {@code java BinCheck.java <own class prefix> <plugin.jar> <file listing the API classpath jars, one per
 * line> [own class to leave out ...]}. Left out are classes that the plugin does not load on servers with this API.
 * Needs Java 25 (java.lang.classfile); exits with 1 if anything does not resolve.
 */
public class BinCheck {

    static final List<String> CHECKED = List.of("org/bukkit/", "io/papermc/", "com/destroystokyo/", "net/kyori/",
            "net/md_5/", "org/spigotmc/", "com/mojang/brigadier/", "com/google/gson/", "com/google/common/", "org/slf4j/",
            "org/apache/logging/", "org/jetbrains/annotations/", "it/unimi/");

    static final Map<String, byte[]> api = new HashMap<>();
    static final Map<String, Optional<ClassModel>> parsed = new HashMap<>();
    static final Set<String> own = new TreeSet<>();
    /** What does not resolve, and the plugin's classes that use it. */
    static final Map<String, Set<String>> problems = new TreeMap<>();

    public static void main(String[] args) throws Exception {
        String ownPrefix = args[0];
        for (String line : Files.readAllLines(Path.of(args[2]))) {
            if (line.endsWith(".jar")) {
                readApi(Path.of(line.trim()));
            }
        }
        List<String> notLoaded = List.of(args).subList(3, args.length);
        for (ClassModel model : readPlugin(Path.of(args[1]))) {
            // Shaded libraries are not ours to fix.
            String name = model.thisClass().asInternalName();
            if (name.startsWith(ownPrefix) && !notLoaded.contains(name)) {
                check(model);
            }
        }
        System.out.println(problems.size() + " binary compatibility problem(s) against " + Path.of(args[2]).getFileName());
        problems.forEach((problem, users) -> System.out.println("  " + problem + "\n      used by " + users));
        System.exit(problems.isEmpty() ? 0 : 1);
    }

    static void readApi(Path file) throws IOException {
        try (JarFile jar = new JarFile(file.toFile())) {
            for (JarEntry entry : jar.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                String name = entry.getName().substring(0, entry.getName().length() - ".class".length());
                if (!api.containsKey(name)) {
                    api.put(name, jar.getInputStream(entry).readAllBytes());
                }
            }
        }
    }

    static List<ClassModel> readPlugin(Path file) throws IOException {
        List<ClassModel> models = new ArrayList<>();
        try (JarFile jar = new JarFile(file.toFile())) {
            for (JarEntry entry : jar.stream().toList()) {
                if (entry.getName().endsWith(".class") && !entry.getName().contains("META-INF")) {
                    ClassModel model = ClassFile.of().parse(jar.getInputStream(entry).readAllBytes());
                    own.add(model.thisClass().asInternalName());
                    models.add(model);
                }
            }
        }
        return models;
    }

    static void check(ClassModel model) {
        String user = model.thisClass().asInternalName();
        for (PoolEntry entry : model.constantPool()) {
            if (entry instanceof ClassEntry type) {
                checkClass(element(type.asInternalName()), user);
            } else if (entry instanceof MemberRefEntry member) {
                checkMember(member, user);
            }
        }
    }

    static void checkClass(String name, String user) {
        if (checked(name) && !own.contains(name) && !api.containsKey(name)) {
            report("missing class " + name, user);
        }
    }

    static void checkMember(MemberRefEntry member, String user) {
        String owner = element(member.owner().asInternalName());
        // A class that is not there at all is reported as a missing class.
        if (!checked(owner) || own.contains(owner) || !api.containsKey(owner)) {
            return;
        }
        String name = member.name().stringValue();
        String type = member.type().stringValue();
        boolean field = member instanceof FieldRefEntry;
        boolean ofInterface = member instanceof InterfaceMethodRefEntry;
        if (!field && !name.equals("<init>") && isInterface(owner) != ofInterface) {
            report("class/interface change " + owner + "." + name + type, user);
        } else if (!resolves(owner, name, type, field, new TreeSet<>())) {
            report((field ? "field " : ofInterface ? "imethod " : "method ") + owner + "." + name + type, user);
        }
    }

    static void report(String problem, String user) {
        problems.computeIfAbsent(problem, k -> new TreeSet<>()).add(user);
    }

    static String element(String name) {
        while (name.startsWith("[")) {
            name = name.substring(1);
        }
        if (name.startsWith("L") && name.endsWith(";")) {
            name = name.substring(1, name.length() - 1);
        }
        return name;
    }

    /** A method call compiled for a class fails on a version where that type is an interface, and the other way round. */
    static boolean isInterface(String name) {
        return model(name).map(m -> m.flags().has(java.lang.reflect.AccessFlag.INTERFACE)).orElse(false);
    }

    static boolean checked(String name) {
        return CHECKED.stream().anyMatch(name::startsWith);
    }

    static Optional<ClassModel> model(String name) {
        return parsed.computeIfAbsent(name, n -> {
            byte[] bytes = api.get(n);
            if (bytes == null) {
                // JDK classes come from the running JDK (the plugin is compiled with --release 21 against it).
                try (var in = ClassLoader.getSystemResourceAsStream(n + ".class")) {
                    bytes = in == null ? null : in.readAllBytes();
                } catch (IOException e) {
                    bytes = null;
                }
            }
            return bytes == null ? Optional.empty() : Optional.of(ClassFile.of().parse(bytes));
        });
    }

    /** Looks the member up in the class, its superclasses and interfaces; a JDK supertype counts as resolved. */
    static boolean resolves(String owner, String name, String type, boolean field, Set<String> seen) {
        if (!seen.add(owner)) {
            return false;
        }
        Optional<ClassModel> model = model(owner);
        if (model.isEmpty()) {
            return !checked(owner) && !owner.startsWith("java/"); // a library outside the checked packages
        }
        ClassModel m = model.get();
        if (field ? declaresField(m, name, type) : declaresMethod(m, name, type)) {
            return true;
        }
        return Stream.concat(m.superclass().stream(), m.interfaces().stream())
                .anyMatch(parent -> resolves(parent.asInternalName(), name, type, field, seen));
    }

    static boolean declaresField(ClassModel model, String name, String type) {
        return model.fields().stream().anyMatch(field ->
                field.fieldName().stringValue().equals(name) && field.fieldType().stringValue().equals(type));
    }

    static boolean declaresMethod(ClassModel model, String name, String type) {
        return model.methods().stream().anyMatch(method ->
                method.methodName().stringValue().equals(name) && method.methodType().stringValue().equals(type));
    }
}
