package com.ilanguard.aiagent.inventory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Depodaki mevcut testlerin envanteri: hangi sınıfta, hangi katmanda, hangi adla hangi test var.
 *
 * <p>Envanter kaynak koddan çıkarılır (testler çalıştırılmaz). İki amaca hizmet eder: test kaynakları
 * dil modeline eksik test analizi için verilir; modelin "şu test bunu kapsıyor" dediği her atıf da
 * bu envantere karşı denetlenir, böylece var olmayan bir teste yapılan atıf yakalanır.
 */
public final class TestInventory {

    private static final Pattern TEST_ANNOTATION = Pattern.compile("^@(Test|ParameterizedTest|RepeatedTest)\\b.*");
    private static final Pattern DISPLAY_NAME = Pattern.compile("@DisplayName\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*\\)");
    private static final Pattern METHOD = Pattern.compile("\\bvoid\\s+(\\w+)\\s*\\(");

    /** Bir test sınıfının kaynak dosyası ve içindeki testler. */
    public record TestClass(TestLevel level, String name, String path, String source, List<TestCaseInfo> tests) {
    }

    private final List<TestClass> classes;

    private TestInventory(List<TestClass> classes) {
        this.classes = List.copyOf(classes);
    }

    /**
     * @param testSourceRoot   test kaynak kökü ({@code src/test/java})
     * @param excludedPackages envantere alınmayacak paket yolları (ör. {@code com/ilanguard/aiagent})
     */
    public static TestInventory scan(Path testSourceRoot, String... excludedPackages) {
        List<TestClass> classes = new ArrayList<>();
        try (Stream<Path> files = Files.walk(testSourceRoot)) {
            for (Path file : files.filter(Files::isRegularFile).sorted(Comparator.comparing(Path::toString)).toList()) {
                String relative = testSourceRoot.relativize(file).toString().replace('\\', '/');
                if (!relative.endsWith(".java") || isExcluded(relative, excludedPackages)) {
                    continue;
                }
                String className = file.getFileName().toString().replaceFirst("\\.java$", "");
                TestLevel level = TestLevel.ofClassName(className);
                if (level == null) {
                    continue;
                }
                String source = Files.readString(file);
                List<TestCaseInfo> tests = testsIn(level, className, source);
                if (!tests.isEmpty()) {
                    classes.add(new TestClass(level, className, relative, source, tests));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Test kaynakları okunamadı: " + testSourceRoot, e);
        }
        return new TestInventory(classes);
    }

    private static boolean isExcluded(String relativePath, String[] excludedPackages) {
        for (String excluded : excludedPackages) {
            if (relativePath.startsWith(excluded + "/")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bir test, {@code @Test} ya da {@code @ParameterizedTest} ile başlayan ve yöntem bildirimiyle biten
     * satır grubudur; aradaki {@code @DisplayName} testin adını verir.
     */
    static List<TestCaseInfo> testsIn(TestLevel level, String className, String source) {
        List<TestCaseInfo> tests = new ArrayList<>();
        boolean insideTest = false;
        boolean parameterized = false;
        String displayName = null;
        for (String line : source.lines().toList()) {
            String trimmed = line.strip();
            Matcher annotation = TEST_ANNOTATION.matcher(trimmed);
            if (annotation.matches()) {
                insideTest = true;
                parameterized = !annotation.group(1).equals("Test");
                displayName = null;
            }
            if (!insideTest) {
                continue;
            }
            Matcher name = DISPLAY_NAME.matcher(trimmed);
            if (name.find()) {
                displayName = name.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
            }
            Matcher method = METHOD.matcher(trimmed);
            if (!trimmed.startsWith("@") && method.find()) {
                String methodName = method.group(1);
                tests.add(new TestCaseInfo(level, className, methodName,
                        displayName == null ? methodName : displayName, parameterized));
                insideTest = false;
            }
        }
        return tests;
    }

    public List<TestClass> classes() {
        return classes;
    }

    public List<TestCaseInfo> tests() {
        return classes.stream().flatMap(testClass -> testClass.tests().stream()).toList();
    }

    /** Geçerli test atıfları ({@code SinifAdi#yontemAdi}). */
    public Set<String> refs() {
        Set<String> refs = new LinkedHashSet<>();
        tests().forEach(test -> refs.add(test.ref()));
        return refs;
    }

    public long count(TestLevel level) {
        return tests().stream().filter(test -> test.level() == level).count();
    }
}
