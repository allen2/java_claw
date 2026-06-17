package com.claw.cli.render;

/**
 * 简单的 Markdown → ANSI 转义渲染器
 * 支持：加粗、代码块、行内代码、标题
 */
public class MarkdownAnsiRenderer {

    // ANSI 转义码常量
    private static final String RESET  = "\u001B[0m";
    private static final String BOLD   = "\u001B[1m";
    private static final String CYAN   = "\u001B[36m";
    private static final String YELLOW = "\u001B[33m";
    private static final String GREEN  = "\u001B[32m";

    /**
     * 将 Markdown 文本渲染为带 ANSI 颜色的字符串
     *
     * @param markdown 原始 Markdown 文本
     * @return 带 ANSI 颜色的字符串
     */
    public String render(String markdown) {
        if (markdown == null || markdown.isEmpty()) {
            return markdown;
        }

        StringBuilder result = new StringBuilder();
        String[] lines = markdown.split("\n", -1);
        boolean inCodeBlock = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];

            // 代码块处理（```）
            if (line.startsWith("```")) {
                inCodeBlock = !inCodeBlock;
                if (inCodeBlock) {
                    result.append(GREEN);
                } else {
                    result.append(RESET);
                }
                result.append(line);
            } else if (inCodeBlock) {
                // 代码块内容原样输出（颜色已在上方设置）
                result.append(line);
            } else {
                // 标题处理
                if (line.startsWith("### ")) {
                    result.append(BOLD).append(CYAN).append(line).append(RESET);
                } else if (line.startsWith("## ")) {
                    result.append(BOLD).append(CYAN).append(line).append(RESET);
                } else if (line.startsWith("# ")) {
                    result.append(BOLD).append(YELLOW).append(line).append(RESET);
                } else {
                    // 行内格式处理
                    result.append(renderInline(line));
                }
            }

            if (i < lines.length - 1) {
                result.append("\n");
            }
        }

        return result.toString();
    }

    /**
     * 处理行内 Markdown 格式（加粗、行内代码）
     *
     * @param line 单行文本
     * @return 渲染后的行文本
     */
    private String renderInline(String line) {
        // 处理行内代码 `code`
        line = renderPattern(line, "`", "`", GREEN, RESET);
        // 处理加粗 **text**
        line = renderPattern(line, "**", "**", BOLD, RESET);
        return line;
    }

    /**
     * 替换特定标记之间的文本为带颜色版本
     */
    private String renderPattern(String text, String open, String close,
                                  String openAnsi, String closeAnsi) {
        StringBuilder sb = new StringBuilder();
        int start = 0;

        while (true) {
            int openIdx = text.indexOf(open, start);
            if (openIdx < 0) {
                sb.append(text.substring(start));
                break;
            }

            int closeIdx = text.indexOf(close, openIdx + open.length());
            if (closeIdx < 0) {
                sb.append(text.substring(start));
                break;
            }

            sb.append(text, start, openIdx);
            sb.append(openAnsi);
            sb.append(text, openIdx + open.length(), closeIdx);
            sb.append(closeAnsi);
            start = closeIdx + close.length();
        }

        return sb.toString();
    }
}
