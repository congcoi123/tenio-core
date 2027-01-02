/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.common.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Enforces constructor-owned instance initialization and guarded framework logging in source,
 * including production utilities, shared logger implementation and first-party fixtures.
 */
class SourceConventionTest {

    /**
     * All runtime artifact source trees, including their tests.
     */
    private static final List<String> SOURCE_ROOTS = List.of(
        "src", "../benchmarks/foundation/src");

    /**
     * TenIO logging operations and their required enabled level.
     */
    private static final Map<String, String> LEVELS = Map.of(
        "debug", "Debug", "debugEvent", "Debug", "trace", "Trace", "info", "Info",
        "warn", "Warn", "error", "Error");

    /**
     * Direct logging backends that bypass the TenIO logger abstraction.
     */
    private static final Set<String> BACKENDS = Set.of(
        "System.getLogger", "LogManager.getLogger", "LoggerFactory.getLogger", "Logger.getLogger");

    /**
     * Raw logger types and factory imports; backend configuration in tests remains independent.
     */
    private static final Set<String> RAW_IMPORTS = Set.of(
        "java.lang.System.Logger", "java.util.logging.Logger", "org.slf4j.Logger",
        "org.slf4j.LoggerFactory", "org.apache.logging.log4j.Logger", "org.apache.logging.log4j.LogManager");

    /**
     * Creates the source convention fixture.
     */
    SourceConventionTest() {
    }

    /**
     * Checks every named Java type and production log invocation in the current repository.
     *
     * @throws IOException if a source cannot be read
     */
    @Test
    void sourceUsesConstructorInitializationAndGuardedLogging() throws IOException {
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("src/main/java/com/tenio/common"))) {
            root = root.getParent();
        }
        assertTrue(root != null, "TenIO Foundation source root must exist");
        List<Path> sources = new ArrayList<>();
        for (String directory : SOURCE_ROOTS) {
            Path source = root.resolve(directory);
            // The repository-local verification helpers are not part of public checkouts.
            if (directory.equals("tools/verification") && !Files.isDirectory(source)) {
                continue;
            }
            assertTrue(Files.isDirectory(source), () -> "Missing source root: " + source);
            try (var files = Files.walk(source)) {
                sources.addAll(files.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.toString().replace('\\', '/').contains("/target/"))
                    .toList());
            }
        }
        List<String> violations = audit(sources, false);
        assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
    }

    /**
     * Proves that the source check rejects raw loggers, unguarded logging and inline fields,
     * but accepts constructor assignment, guarded calls, and compile-time constants.
     *
     * @param temporary isolated directory
     * @throws IOException if a fixture cannot be written
     */
    @Test
    void conventionRejectsInvalidSourceButAcceptsGuardedSource(@TempDir Path temporary)
        throws IOException {
        Path invalid = temporary.resolve("Invalid.java");
        Files.writeString(invalid, """
            import static java.lang.System.getLogger;
            import org.slf4j.Logger;
            class Invalid {
                private final Object field = new Object();
                void sample() {
                    System.getLogger("test");
                    debug("not guarded");
                    buildgen("not guarded");
                    if (isInfoEnabled()) { warn("wrong level"); }
                    if (isWarnEnabled() || ready()) { warn("wrong branch"); }
                }
            }
            """);
        assertEquals(8, audit(List.of(invalid), true).size());
        Path valid = temporary.resolve("Valid.java");
        Files.writeString(valid, """
            class Valid {
                private final Object field;
                private static final int LIMIT = 7;
                Valid() { field = new Object(); }
                void sample() {
                    if (isDebugEnabled()) { debug("guarded"); }
                    if (logger.isWarnEnabled() && ready()) { logger.warn("guarded"); }
                    if (!isInfoEnabled()) { return; }
                    info("guarded");
                }
            }
            """);
        assertTrue(audit(List.of(valid), true).isEmpty());
    }

    private static List<String> audit(List<Path> sources, boolean fixture) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        List<String> failures = new ArrayList<>();
        try (var files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            var task = (JavacTask) compiler.getTask(null, files, diagnostics, List.of("-proc:none"),
                null, files.getJavaFileObjectsFromPaths(sources));
            var positions = Trees.instance(task).getSourcePositions();
            for (CompilationUnitTree unit : task.parse()) {
                String source = Path.of(unit.getSourceFile().toUri()).toString().replace('\\', '/');
                boolean production = fixture || source.contains("/src/main/java/");
                boolean loggerBackend = !fixture && (source.endsWith("/com/tenio/common/logger/AbstractLogger.java")
                    || source.endsWith("/com/tenio/common/logger/SystemLogger.java"));
                new TreePathScanner<Void, Void>() {
                    private void reject(Tree tree, String reason) {
                        long position = positions.getStartPosition(unit, tree);
                        failures.add(source + ":" + unit.getLineMap().getLineNumber(position) + ": " + reason);
                    }

                    @Override
                    public Void visitImport(ImportTree imported, Void unused) {
                        String qualified = imported.getQualifiedIdentifier().toString();
                        if (production && !loggerBackend && (RAW_IMPORTS.contains(qualified)
                            || imported.isStatic() && BACKENDS.stream().anyMatch(backend ->
                            qualified.equals(backend) || qualified.endsWith("." + backend)))) {
                            reject(imported, "use the TenIO logger abstraction rather than " + qualified);
                        }
                        return super.visitImport(imported, unused);
                    }

                    @Override
                    public Void visitVariable(VariableTree variable, Void unused) {
                        if (getCurrentPath().getParentPath().getLeaf() instanceof ClassTree owner
                            && owner.getSimpleName().length() > 0
                            && owner.getKind() != Tree.Kind.INTERFACE
                            && owner.getKind() != Tree.Kind.ANNOTATION_TYPE
                            && variable.getInitializer() != null
                            && !variable.getModifiers().getFlags().contains(Modifier.STATIC)) {
                            reject(variable, "initialize instance field " + variable.getName() + " in a constructor");
                        }
                        return super.visitVariable(variable, unused);
                    }

                    @Override
                    public Void visitBlock(BlockTree block, Void unused) {
                        if (!block.isStatic()
                            && getCurrentPath().getParentPath().getLeaf() instanceof ClassTree owner
                            && owner.getSimpleName().length() > 0) {
                            reject(block, "initialize instance state in a constructor, not an initializer block");
                        }
                        return super.visitBlock(block, unused);
                    }

                    @Override
                    public Void visitMethodInvocation(MethodInvocationTree invocation, Void unused) {
                        if (production) {
                            String method = invocation.getMethodSelect().toString();
                            int separator = method.lastIndexOf('.');
                            String name = method.substring(separator + 1);
                            if ((!loggerBackend || !method.equals("LogManager.getLogger"))
                                && (BACKENDS.stream().anyMatch(backend -> method.equals(backend)
                                || method.endsWith("." + backend)) || name.equals("printStackTrace"))) {
                                reject(invocation, "use the TenIO logger abstraction instead of " + method);
                            } else if (LEVELS.containsKey(name) || name.equals("buildgen")) {
                                String receiver = separator < 0 || loggerBackend && method.startsWith("logger.")
                                    ? "" : method.substring(0, separator + 1);
                                String level = LEVELS.get(name);
                                if (!hasGuard(getCurrentPath(), receiver, level)) {
                                    reject(invocation, "guard " + method + " before constructing log arguments");
                                }
                            }
                        }
                        return super.visitMethodInvocation(invocation, unused);
                    }
                }.scan(unit, null);
            }
        }
        assertTrue(diagnostics.getDiagnostics().stream().noneMatch(d -> d.getKind() == Diagnostic.Kind.ERROR),
            () -> "Could not parse source: " + diagnostics.getDiagnostics());
        return failures;
    }

    private static boolean hasGuard(TreePath path, String receiver, String level) {
        Tree child = path.getLeaf();
        for (TreePath cursor = path.getParentPath(); cursor != null; cursor = cursor.getParentPath()) {
            Tree parent = cursor.getLeaf();
            if (parent instanceof IfTree branch && child == branch.getThenStatement()
                && enabled(branch.getCondition(), receiver, level)) {
                return true;
            }
            if (parent instanceof BlockTree block) {
                for (Tree statement : block.getStatements()) {
                    if (statement == child) {
                        break;
                    }
                    if (statement instanceof IfTree branch && branch.getElseStatement() == null
                        && exits(branch.getThenStatement()) && disabled(branch.getCondition(), receiver, level)) {
                        return true;
                    }
                }
            }
            // A guard outside a deferred callback or a method does not protect its execution.
            if (parent.getKind() == Tree.Kind.METHOD || parent.getKind() == Tree.Kind.LAMBDA_EXPRESSION) {
                return false;
            }
            child = parent;
        }
        return false;
    }

    private static boolean exits(Tree statement) {
        return statement instanceof ReturnTree
            || statement instanceof BlockTree block && !block.getStatements().isEmpty()
            && block.getStatements().getLast() instanceof ReturnTree;
    }

    private static boolean disabled(ExpressionTree condition, String receiver, String level) {
        Tree expression = unwrap(condition);
        return expression instanceof UnaryTree unary && unary.getKind() == Tree.Kind.LOGICAL_COMPLEMENT
            && enabled(unary.getExpression(), receiver, level);
    }

    private static boolean enabled(ExpressionTree condition, String receiver, String level) {
        Tree expression = unwrap(condition);
        if (expression instanceof BinaryTree binary && binary.getKind() == Tree.Kind.CONDITIONAL_AND) {
            return enabled(binary.getLeftOperand(), receiver, level)
                || enabled(binary.getRightOperand(), receiver, level);
        }
        if (expression instanceof MethodInvocationTree invocation && invocation.getArguments().isEmpty()) {
            String method = invocation.getMethodSelect().toString();
            if (level != null) {
                return method.equals(receiver + "is" + level + "Enabled");
            }
            return LEVELS.values().stream().anyMatch(candidate ->
                method.equals(receiver + "is" + candidate + "Enabled"));
        }
        return false;
    }

    private static Tree unwrap(Tree tree) {
        while (tree instanceof ParenthesizedTree parentheses) {
            tree = parentheses.getExpression();
        }
        return tree;
    }
}
