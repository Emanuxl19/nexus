package dev.nexus.bytecode;

import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.Opcodes;

/** Decodes access flags. The same bit means different things on classes, fields and methods. */
final class Modifiers {

    static final int CLASS_FILE_MASK = 0xFFFF;

    private Modifiers() {
    }

    static List<String> ofClass(int access) {
        List<String> names = visibility(access);
        add(names, access, Opcodes.ACC_STATIC, "static");
        add(names, access, Opcodes.ACC_FINAL, "final");
        add(names, access, Opcodes.ACC_ABSTRACT, "abstract");
        add(names, access, Opcodes.ACC_INTERFACE, "interface");
        add(names, access, Opcodes.ACC_ANNOTATION, "annotation");
        add(names, access, Opcodes.ACC_ENUM, "enum");
        add(names, access, Opcodes.ACC_RECORD, "record");
        add(names, access, Opcodes.ACC_MODULE, "module");
        add(names, access, Opcodes.ACC_SYNTHETIC, "synthetic");
        add(names, access, Opcodes.ACC_DEPRECATED, "deprecated");
        return List.copyOf(names);
    }

    static List<String> ofField(int access) {
        List<String> names = visibility(access);
        add(names, access, Opcodes.ACC_STATIC, "static");
        add(names, access, Opcodes.ACC_FINAL, "final");
        add(names, access, Opcodes.ACC_VOLATILE, "volatile");
        add(names, access, Opcodes.ACC_TRANSIENT, "transient");
        add(names, access, Opcodes.ACC_ENUM, "enum");
        add(names, access, Opcodes.ACC_SYNTHETIC, "synthetic");
        add(names, access, Opcodes.ACC_DEPRECATED, "deprecated");
        return List.copyOf(names);
    }

    static List<String> ofMethod(int access) {
        List<String> names = visibility(access);
        add(names, access, Opcodes.ACC_STATIC, "static");
        add(names, access, Opcodes.ACC_FINAL, "final");
        add(names, access, Opcodes.ACC_ABSTRACT, "abstract");
        add(names, access, Opcodes.ACC_SYNCHRONIZED, "synchronized");
        add(names, access, Opcodes.ACC_NATIVE, "native");
        add(names, access, Opcodes.ACC_STRICT, "strictfp");
        add(names, access, Opcodes.ACC_BRIDGE, "bridge");
        add(names, access, Opcodes.ACC_VARARGS, "varargs");
        add(names, access, Opcodes.ACC_SYNTHETIC, "synthetic");
        add(names, access, Opcodes.ACC_DEPRECATED, "deprecated");
        return List.copyOf(names);
    }

    private static List<String> visibility(int access) {
        List<String> names = new ArrayList<>();
        add(names, access, Opcodes.ACC_PUBLIC, "public");
        add(names, access, Opcodes.ACC_PROTECTED, "protected");
        add(names, access, Opcodes.ACC_PRIVATE, "private");
        return names;
    }

    private static void add(List<String> names, int access, int flag, String name) {
        if ((access & flag) != 0) {
            names.add(name);
        }
    }
}
