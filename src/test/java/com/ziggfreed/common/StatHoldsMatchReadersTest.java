package com.ziggfreed.common;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.damage.DamageResistances;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;

/**
 * A step that caps a stat or asks whether it counts at all has a declared hold ({@link StatHolds}) that makes the very
 * same call, so a page never says a stat counts where the step that pays it is switched off, nor under another cap.
 *
 * <p><b>What it reads</b>: the compiled classes of every module (the calls themselves, method references and lambdas
 * among them), never source text, found by walking the source trees so a new module is covered the day it appears. A
 * hold is any method answering a {@code StatHolds.Reader} or {@code StatHolds.Hold}, with whatever it reaches inside its
 * package.
 *
 * <p><b>What fails</b>: a class that makes one of {@link #CALLS} with no hold reaching the same call in its package or in
 * a class it calls; and, for a {@linkplain #SWITCHES switch}, any hold of a class such a step calls in its own package
 * that does not ask it, so one hold of four that forgets it is named.
 */
class StatHoldsMatchReadersTest {

    /** One method, by its class's internal name. */
    private record Member(String owner, String name, String type) {

        String call() {
            return owner + '.' + name;
        }

        /** The class it is written in, a nested class's outermost. */
        String host() {
            int nested = owner.indexOf('$');
            return nested < 0 ? owner : owner.substring(0, nested);
        }

        String inPackage() {
            return owner.substring(0, owner.lastIndexOf('/'));
        }
    }

    /** Does a stat count here at all: asked by the steps that pay it. */
    private static final Set<String> SWITCHES = Set.of(internal(TypedDamageBonuses.class) + ".attackerAllowed",
            internal(DamageResistances.class) + ".allows", "com/ziggfreed/common/world/gather/GatherReads.usesUp");

    /** Every call a step and its hold share: the switches, and the cap a stat's file names. */
    private static final Set<String> CALLS = Stream.concat(SWITCHES.stream(),
            Stream.of(internal(CeilingTags.class) + ".ceilingOf")).collect(Collectors.toSet());

    private static final Set<String> HOLD_TYPES = Set.of(")L" + internal(StatHolds.Reader.class) + ';',
            ")L" + internal(StatHolds.Hold.class) + ';');

    /** Every method of the library with what it calls. */
    private static final Map<Member, Set<Member>> CALLED = new HashMap<>();

    /** Every hold with the shared calls it reaches. */
    private static final Map<Member, Set<String>> HOLDS = new HashMap<>();

    /** Every method that is part of a hold. */
    private static final Set<Member> OF_HOLDS = new HashSet<>();

    @BeforeAll
    static void readTheClasses() throws IOException {
        for (String name : sourceClasses()) {
            readWithNested(name);
        }
        for (Member method : CALLED.keySet()) {
            boolean generic = method.host().equals(internal(StatHolds.class));
            if (!generic && HOLD_TYPES.stream().anyMatch(method.type()::endsWith)) {
                HOLDS.put(method, reachedFrom(method));
            }
        }
    }

    @Test
    void aStepAndItsHoldMakeTheSameCall() {
        List<String> wrong = new ArrayList<>();
        for (String call : CALLS) {
            Map<String, Set<String>> steps = stepsMaking(call);
            if (steps.isEmpty()) {
                wrong.add("no step calls " + call + " any more: name what replaced it here");
            }
            steps.forEach((step, calledClasses) -> check(call, step, calledClasses, wrong));
        }
        wrong.sort(null);
        assertTrue(wrong.isEmpty(), () -> "A stat is read one way and shown another (StatHolds):\n"
                + String.join("\n", wrong));
    }

    private static void check(String call, String step, Set<String> calledClasses, List<String> wrong) {
        String home = new Member(step, "", "").inPackage();
        boolean held = false;
        for (Map.Entry<Member, Set<String>> hold : HOLDS.entrySet()) {
            boolean near = hold.getKey().inPackage().equals(home);
            boolean read = calledClasses.contains(hold.getKey().host()) || hold.getKey().host().equals(step);
            boolean same = hold.getValue().contains(call);
            held |= same && (near || read);
            if (!same && near && read && SWITCHES.contains(call)) {
                wrong.add(step + " asks " + call + ", and the hold " + hold.getKey().call() + " does not");
            }
        }
        if (!held) {
            wrong.add(step + " calls " + call + ", and no hold beside it does");
        }
    }

    /** Every class making {@code call} outside a hold, with every class it calls. */
    private static Map<String, Set<String>> stepsMaking(String call) {
        Map<String, Set<String>> out = new HashMap<>();
        CALLED.forEach((method, called) -> {
            if (!OF_HOLDS.contains(method) && called.stream().anyMatch(one -> one.call().equals(call))) {
                out.put(method.host(), new HashSet<>());
            }
        });
        CALLED.forEach((method, called) -> {
            Set<String> classes = out.get(method.host());
            if (classes != null) {
                called.forEach(one -> classes.add(one.host()));
            }
        });
        return out;
    }

    /** The shared calls {@code hold} makes, itself or through its own package; making an object reaches its methods. */
    private static Set<String> reachedFrom(Member hold) {
        Set<String> out = new HashSet<>();
        Set<Member> seen = new HashSet<>(Set.of(hold));
        Deque<Member> open = new ArrayDeque<>(seen);
        while (!open.isEmpty()) {
            for (Member called : CALLED.getOrDefault(open.pop(), Set.of())) {
                if (CALLS.contains(called.call())) {
                    out.add(called.call());
                    continue;
                }
                if (called.owner().indexOf('/') < 0 || !called.inPackage().equals(hold.inPackage())) {
                    continue;
                }
                List<Member> next = called.name().equals("<init>")
                        ? CALLED.keySet().stream().filter(one -> one.owner().equals(called.owner())).toList()
                        : List.of(called);
                for (Member one : next) {
                    if (seen.add(one)) {
                        open.push(one);
                    }
                }
            }
        }
        OF_HOLDS.addAll(seen);
        return out;
    }

    private static void readWithNested(String name) throws IOException {
        ClassModel read = read(name);
        if (read == null) {
            return;
        }
        var nest = read.findAttribute(Attributes.nestMembers());
        if (nest.isPresent()) {
            for (var nested : nest.get().nestMembers()) {
                read(nested.asInternalName());
            }
        }
    }

    /** The class {@code name}, its methods noted; null for a source file that compiles to no class of its name. */
    private static ClassModel read(String name) throws IOException {
        byte[] bytes;
        try (InputStream in = StatHoldsMatchReadersTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (in == null) {
                return null;
            }
            bytes = in.readAllBytes();
        }
        ClassModel model = ClassFile.of().parse(bytes);
        for (MethodModel method : model.methods()) {
            Set<Member> called = new HashSet<>();
            method.code().ifPresent(code -> {
                for (CodeElement element : code) {
                    note(element, called);
                }
            });
            CALLED.put(new Member(name, method.methodName().stringValue(), method.methodType().stringValue()), called);
        }
        return model;
    }

    private static void note(CodeElement element, Set<Member> called) {
        if (element instanceof InvokeInstruction invoke) {
            called.add(new Member(invoke.owner().asInternalName(), invoke.name().stringValue(),
                    invoke.type().stringValue()));
        } else if (element instanceof InvokeDynamicInstruction dynamic) {
            for (ConstantDesc argument : dynamic.bootstrapArgs()) {
                if (argument instanceof DirectMethodHandleDesc handle && handle.owner().isClassOrInterface()) {
                    String owner = handle.owner().descriptorString();
                    called.add(new Member(owner.substring(1, owner.length() - 1), handle.methodName(),
                            handle.lookupDescriptor()));
                }
            }
        }
    }

    /** Every module's source files as class names, the root's own included. */
    private static List<String> sourceClasses() throws IOException {
        List<Path> trees;
        try (Stream<Path> top = Files.list(Path.of("."))) {
            trees = Stream.concat(Stream.of(Path.of(".")), top.filter(Files::isDirectory))
                    .map(dir -> dir.resolve(Path.of("src", "main", "java"))).filter(Files::isDirectory).toList();
        }
        List<String> out = new ArrayList<>();
        for (Path tree : trees) {
            try (Stream<Path> walk = Files.walk(tree)) {
                walk.filter(file -> file.getFileName().toString().endsWith(".java")).forEach(file -> {
                    String path = tree.relativize(file).toString().replace('\\', '/');
                    out.add(path.substring(0, path.length() - ".java".length()));
                });
            }
        }
        return out;
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }
}
