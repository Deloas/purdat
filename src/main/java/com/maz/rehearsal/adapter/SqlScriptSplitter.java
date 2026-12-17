package com.maz.rehearsal.adapter;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 自研 MySQL 脚本语句切分状态机（规格 §8.2，约 200 行土办法；不引 Druid）。
 *
 * 状态：普通 / 单引号串 / 双引号串 / 反引号标识符 / 行注释 / 块注释 / 条件注释。
 * 规则：
 * - {@code #} 到行尾；{@code --} 仅当后紧跟空白/控制符才是注释（{@code --x} 不是）；
 * - 普通块注释内的分号不切分；{@code /*! ... *}{@code /} 条件注释内容保留并参与切分；
 * - 反斜杠转义与双写闭合符（'' / "" / ``）都处理；
 * - 行首客户端命令 {@code DELIMITER <tok>} 切换终止符（仅提取器层生效，JDBC 不认）；
 * - 剥离 UTF-8 BOM，CRLF 归一为 LF；空语句丢弃；记录行号区间与偏移。
 */
@Component
public class SqlScriptSplitter {

    private enum St {
        NORMAL, SQ, DQ, BT, HASH_COMMENT, DASH_COMMENT, BLOCK_COMMENT, COND_COMMENT
    }

    public List<SplittedStatement> split(String raw) {
        return split(raw, null);
    }

    public List<SplittedStatement> split(String raw, String sourceFile) {
        List<SplittedStatement> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        String s = stripBom(raw).replace("\r\n", "\n").replace('\r', '\n');
        int n = s.length();

        StringBuilder cur = new StringBuilder();
        St state = St.NORMAL;
        St quoteReturn = St.NORMAL;
        String delimiter = ";";

        int line = 1;
        boolean lineBlank = true;        // 当前行是否还没出现非空白字符（识别行首 DELIMITER）
        boolean needStart = true;       // 下一个非空白字符是否为语句起点
        int stmtStartLine = 1;
        int stmtStartOffset = 0;

        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            char next = (i + 1 < n) ? s.charAt(i + 1) : '\0';

            // 行首 DELIMITER 客户端命令（仅普通状态、当前行空白）
            if (state == St.NORMAL && lineBlank && isDelimiterCommand(s, i)) {
                int lineEnd = s.indexOf('\n', i);
                if (lineEnd < 0) {
                    lineEnd = n;
                }
                String cmdLine = s.substring(i, lineEnd).trim();
                String token = cmdLine.substring("DELIMITER".length()).trim();
                if (!token.isEmpty()) {
                    delimiter = token;
                }
                cur.setLength(0);
                i = lineEnd;
                if (i < n && s.charAt(i) == '\n') {
                    i++;
                    line++;
                }
                lineBlank = true;
                needStart = true;
                continue;
            }

            switch (state) {
                case NORMAL -> {
                    if (c == '\'') {
                        state = St.SQ;
                        quoteReturn = St.NORMAL;
                        append(cur, c);
                        i++;
                    } else if (c == '"') {
                        state = St.DQ;
                        quoteReturn = St.NORMAL;
                        append(cur, c);
                        i++;
                    } else if (c == '`') {
                        state = St.BT;
                        quoteReturn = St.NORMAL;
                        append(cur, c);
                        i++;
                    } else if (c == '#') {
                        state = St.HASH_COMMENT;
                        append(cur, c);
                        i++;
                    } else if (c == '-' && next == '-' && (i + 2 >= n || Character.isWhitespace(s.charAt(i + 2)) || isControl(s.charAt(i + 2)))) {
                        state = St.DASH_COMMENT;
                        append(cur, c, next);
                        i += 2;
                    } else if (c == '/' && next == '*') {
                        if (i + 2 < n && s.charAt(i + 2) == '!') {
                            state = St.COND_COMMENT; // 条件注释：内容参与切分
                            append(cur, '/', '*', '!');
                            i += 3;
                        } else {
                            state = St.BLOCK_COMMENT;
                            append(cur, '/', '*');
                            i += 2;
                        }
                    } else if (matchesDelimiter(s, i, delimiter)) {
                        finish(out, cur, stmtStartLine, line, stmtStartOffset, i, sourceFile);
                        cur.setLength(0);
                        i += delimiter.length();
                        lineBlank = true;
                        needStart = true;
                    } else {
                        if (c == '\n') {
                            line++;
                            lineBlank = true;
                        } else if (!Character.isWhitespace(c)) {
                            lineBlank = false;
                            if (needStart) {
                                stmtStartLine = line;
                                stmtStartOffset = i;
                                needStart = false;
                            }
                        }
                        append(cur, c);
                        i++;
                    }
                }
                case COND_COMMENT -> {
                    // 条件注释内部：引号/反引号与终止符照常处理，仅 */ 闭合注释
                    if (c == '*' && next == '/') {
                        state = St.NORMAL;
                        append(cur, '*', '/');
                        i += 2;
                    } else if (c == '\'') {
                        state = St.SQ;
                        quoteReturn = St.COND_COMMENT;
                        append(cur, c);
                        i++;
                    } else if (c == '"') {
                        state = St.DQ;
                        quoteReturn = St.COND_COMMENT;
                        append(cur, c);
                        i++;
                    } else if (c == '`') {
                        state = St.BT;
                        quoteReturn = St.COND_COMMENT;
                        append(cur, c);
                        i++;
                    } else if (matchesDelimiter(s, i, delimiter)) {
                        finish(out, cur, stmtStartLine, line, stmtStartOffset, i, sourceFile);
                        cur.setLength(0);
                        i += delimiter.length();
                        lineBlank = true;
                        needStart = true;
                    } else {
                        if (!Character.isWhitespace(c) && needStart) {
                            stmtStartLine = line;
                            stmtStartOffset = i;
                            needStart = false;
                        }
                        if (c == '\n') {
                            line++;
                            lineBlank = true;
                        } else if (!Character.isWhitespace(c)) {
                            lineBlank = false;
                        }
                        append(cur, c);
                        i++;
                    }
                }
                case SQ, DQ, BT -> {
                    char q = state == St.SQ ? '\'' : state == St.DQ ? '"' : '`';
                    if (c == '\\' && i + 1 < n) {
                        char e = s.charAt(i + 1);
                        append(cur, c, e);
                        if (e == '\n') {
                            line++;
                        }
                        i += 2;
                    } else if (c == q && next == q) {
                        append(cur, c, next); // 双写转义
                        i += 2;
                    } else if (c == q) {
                        append(cur, c);
                        state = quoteReturn;
                        i++;
                    } else {
                        if (c == '\n') {
                            line++;
                        }
                        append(cur, c);
                        i++;
                    }
                }
                case HASH_COMMENT, DASH_COMMENT -> {
                    if (c == '\n') {
                        state = St.NORMAL;
                        line++;
                        lineBlank = true;
                        append(cur, c);
                        i++;
                    } else {
                        append(cur, c);
                        i++;
                    }
                }
                case BLOCK_COMMENT -> {
                    if (c == '*' && next == '/') {
                        state = St.NORMAL;
                        append(cur, '*', '/');
                        i += 2;
                    } else {
                        if (c == '\n') {
                            line++;
                        }
                        append(cur, c);
                        i++;
                    }
                }
            }
        }

        // 末尾无终止符的最后一条
        if (!cur.toString().trim().isEmpty()) {
            finish(out, cur, stmtStartLine, line, stmtStartOffset, n, sourceFile);
        }
        return out;
    }

    private static boolean isControl(char c) {
        return c != '\0' && Character.isISOControl(c);
    }

    private static boolean matchesDelimiter(String s, int pos, String delimiter) {
        if (delimiter == null || delimiter.isEmpty() || pos + delimiter.length() > s.length()) {
            return false;
        }
        return s.regionMatches(false, pos, delimiter, 0, delimiter.length());
    }

    private static boolean isDelimiterCommand(String s, int pos) {
        if (s.length() - pos < 10) {
            return false;
        }
        if (!s.regionMatches(true, pos, "DELIMITER", 0, 9)) {
            return false;
        }
        char after = s.charAt(pos + 9);
        return Character.isWhitespace(after);
    }

    private static void finish(List<SplittedStatement> out, StringBuilder cur,
                               int startLine, int endLine, int startOffset, int endOffset,
                               String sourceFile) {
        String text = cur.toString().trim();
        if (text.isEmpty()) {
            return;
        }
        out.add(new SplittedStatement(text, startLine, Math.max(startLine, endLine),
                startOffset, endOffset, sourceFile));
    }

    private static String stripBom(String s) {
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') {
            return s.substring(1);
        }
        return s;
    }

    private static void append(StringBuilder sb, char... chars) {
        for (char c : chars) {
            sb.append(c);
        }
    }
}
