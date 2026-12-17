package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.SourceRef;
import com.maz.rehearsal.common.model.SourceType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 文件/目录浅提取（规格 §8.4，VS-1.1 才开放 UI，但后端提取器与单测随 VS-1 落地）。
 * 只递归收集 *.sql，按 Flyway 命名做确定性排序；不连 flyway_schema_history、不做 checksum。
 */
@Component
public class FileChangeAdapter implements ChangeAdapter {

    static final Pattern VERSIONED = Pattern.compile("^V(\\d+(?:[._]\\d+)*)__.+\\.sql$", Pattern.CASE_INSENSITIVE);
    static final Pattern REPEATABLE = Pattern.compile("^R__.+\\.sql$", Pattern.CASE_INSENSITIVE);
    static final Pattern UNDO = Pattern.compile("^U(\\d+)__.+\\.sql$", Pattern.CASE_INSENSITIVE);

    private final ScriptParsingService parsingService;

    public FileChangeAdapter(ScriptParsingService parsingService) {
        this.parsingService = parsingService;
    }

    @Override
    public SourceType type() {
        return SourceType.FILE;
    }

    @Override
    public ExtractedScript extract(SourceRef ref) {
        Path root = ref.path();
        List<ParseIssue> issues = new ArrayList<>();
        if (root == null || !Files.exists(root)) {
            return new ExtractedScript(List.of(), List.of(),
                    List.of(new ParseIssue("PATH_NOT_FOUND", "文件/目录不存在: " + root, null)));
        }
        List<Path> sqlFiles = collectSqlFiles(root);
        sqlFiles.sort(flywayAwareComparator(root));

        List<com.maz.rehearsal.common.model.StatementDraft> all = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        int globalSeq = 0;
        for (Path file : sqlFiles) {
            String relative = root.toAbsolutePath().getParent() != null && Files.isDirectory(root)
                    ? root.relativize(file).toString().replace('\\', '/')
                    : file.getFileName().toString();
            String text;
            try {
                text = decodeStrict(file);
            } catch (CharacterCodingException e) {
                // 解码失败必须报 issue，禁止静默乱码（规格 §8.2）
                issues.add(new ParseIssue("DECODE_FAILED",
                        "非 UTF-8 文件已跳过: " + relative + " (" + e.getMessage() + ")", null));
                continue;
            } catch (IOException e) {
                issues.add(new ParseIssue("READ_FAILED", "读取失败: " + relative + " (" + e.getMessage() + ")", null));
                continue;
            }
            ExtractedScript one = parsingService.parseText(text, SourceType.FILE, relative);
            for (var d : one.statements()) {
                globalSeq++;
                all.add(new com.maz.rehearsal.common.model.StatementDraft(
                        globalSeq, d.rawSql(), d.kind(), d.object(), d.source(), d.parseStatus(),
                        d.issues(), d.startLine(), d.endLine(), d.executable(), d.routineBody(),
                        d.transactionControl()));
            }
            ignored.addAll(one.ignoredStatements());
            issues.addAll(one.globalIssues());
        }
        return new ExtractedScript(all, ignored, issues);
    }

    static List<Path> collectSqlFiles(Path root) {
        try (Stream<Path> stream = Files.walk(root)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".sql"))
                    .collect(java.util.stream.Collectors.toList());
        } catch (IOException e) {
            return List.of();
        }
    }

    /**
     * 排序（规格 §8.4）：版本化 V/U 按 [._] 分段数值比较，同版本按路径字典序；
     * 非 Flyway 文件按相对路径字典序；R__ 统一排在版本化之后。
     * 确定性细化：V/U → 普通文件 → R__（规格未规定普通与 R 的先后，此处固定并在报告注明）。
     */
    static Comparator<Path> flywayAwareComparator(Path root) {
        return (a, b) -> {
            String na = a.getFileName().toString();
            String nb = b.getFileName().toString();
            int ca = category(na);
            int cb = category(nb);
            if (ca != cb) {
                return Integer.compare(ca, cb);
            }
            if (ca == 0) {
                long[] va = versionSegments(na);
                long[] vb = versionSegments(nb);
                int cmp = compareVersion(va, vb);
                if (cmp != 0) {
                    return cmp;
                }
            }
            String ra = relativeKey(root, a);
            String rb = relativeKey(root, b);
            return ra.compareToIgnoreCase(rb);
        };
    }

    /** 0=版本化 V/U；1=普通；2=可重复 R。 */
    private static int category(String name) {
        if (VERSIONED.matcher(name).matches() || UNDO.matcher(name).matches()) {
            return 0;
        }
        if (REPEATABLE.matcher(name).matches()) {
            return 2;
        }
        return 1;
    }

    static long[] versionSegments(String name) {
        Matcher mv = VERSIONED.matcher(name);
        String raw = null;
        if (mv.matches()) {
            raw = mv.group(1);
        } else {
            Matcher mu = UNDO.matcher(name);
            if (mu.matches()) {
                raw = mu.group(1);
            }
        }
        if (raw == null) {
            return new long[0];
        }
        String[] parts = raw.split("[._]");
        long[] seg = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            seg[i] = Long.parseLong(parts[i]);
        }
        return seg;
    }

    private static int compareVersion(long[] a, long[] b) {
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            long x = i < a.length ? a[i] : 0;
            long y = i < b.length ? b[i] : 0;
            if (x != y) {
                return Long.compare(x, y);
            }
        }
        return 0;
    }

    private static String relativeKey(Path root, Path file) {
        if (Files.isDirectory(root)) {
            return root.relativize(file).toString().replace('\\', '/');
        }
        return file.getFileName().toString();
    }

    private static String decodeStrict(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }
}
