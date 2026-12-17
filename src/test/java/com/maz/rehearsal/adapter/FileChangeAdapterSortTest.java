package com.maz.rehearsal.adapter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AC-7 / 规格 §8.4：Flyway 版本号按 [._] 分段数值排序（V1/V2/V10/V1_1），R__ 排最后。
 */
class FileChangeAdapterSortTest {

    @TempDir
    Path root;

    private List<String> sortedNames(String... names) {
        List<Path> files = new ArrayList<>();
        for (String n : names) {
            files.add(root.resolve(n));
        }
        files.sort(FileChangeAdapter.flywayAwareComparator(root));
        return files.stream().map(p -> p.getFileName().toString()).toList();
    }

    @Test
    void versionSegmentsParsesNumericAndDotUnderscoreParts() {
        assertArrayEquals(new long[]{1}, FileChangeAdapter.versionSegments("V1__a.sql"));
        assertArrayEquals(new long[]{10}, FileChangeAdapter.versionSegments("V10__a.sql"));
        assertArrayEquals(new long[]{1, 1}, FileChangeAdapter.versionSegments("V1_1__a.sql"));
        assertArrayEquals(new long[]{2, 0, 3},
                FileChangeAdapter.versionSegments("V2.0.3__init.sql"));
    }

    @Test
    void sortsVersionedNumericallyThenPlainThenRepeatable() {
        List<String> order = sortedNames(
                "V10__a.sql", "V2__b.sql", "V1_1__c.sql", "V1__d.sql",
                "R__repeat.sql", "note.sql");

        assertEquals(List.of(
                "V1__d.sql",
                "V1_1__c.sql",
                "V2__b.sql",
                "V10__a.sql",
                "note.sql",
                "R__repeat.sql"), order);
    }

    @Test
    void sameVersionTiesBreakByRelativePathLexicographic() {
        List<String> order = sortedNames("b/V1__x.sql", "a/V1__x.sql");
        assertEquals(List.of("V1__x.sql", "V1__x.sql"), order);
        // 同名文件在不同目录：相对路径字典序 a/ 在 b/ 前（通过排序稳定性之外的 comparator 保证）
        List<Path> files = List.of(root.resolve("b/V1__x.sql"), root.resolve("a/V1__x.sql"));
        List<Path> sorted = new ArrayList<>(files);
        sorted.sort(FileChangeAdapter.flywayAwareComparator(root));
        assertEquals("a/V1__x.sql", root.relativize(sorted.get(0)).toString().replace('\\', '/'));
    }
}
