package com.codelensai.backend.services.indexing;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class CodeChunkingService {
    public record Chunk(int index, String content, int startLine, int endLine, int tokenCount, String hash) {}

    private static final Encoding TOKENS = Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
    private static final Pattern DECLARATION = Pattern.compile(
            "[ \\t]*(?:#{1,6} |(?:public|private|protected|export|class|interface|enum|record|def|func|function|fn|impl|struct|async|module|package|type)\\b)");
    private final int size;
    private final int overlap;

    public CodeChunkingService(@Value("${app.indexing.chunk-size}") int size,
                               @Value("${app.indexing.chunk-overlap}") int overlap) {
        if (size < 8 || overlap < 0 || overlap > size / 2) {
            throw new IllegalArgumentException("Chunk size must be at least 8 and overlap between 0 and half the size");
        }
        this.size = size;
        this.overlap = overlap;
    }

    public static int countTokens(String text) {
        return TOKENS.countTokensOrdinary(text);
    }

    public List<Chunk> split(String source) {
        if (source == null || source.isEmpty()) return List.of();
        var tokens = TOKENS.encodeOrdinary(source);
        int[] cuts = offsets(source, tokens);
        int[] lines = lineNumbers(source);
        var chunks = new ArrayList<Chunk>();
        for (int start = 0; start < tokens.size();) {
            int end = start + Math.min(size, tokens.size() - start);
            if (end < tokens.size()) end = preferredEnd(source, cuts, start, end);
            String content;
            int count;
            // Re-tokenizing a standalone slice can differ at its edges.
            while (true) {
                while (end > start && cuts[end] < 0) end--;
                if (end <= start) throw new IllegalStateException("No safe chunk boundary");
                content = source.substring(cuts[start], cuts[end]);
                count = TOKENS.countTokensOrdinary(content);
                if (count <= size) break;
                end--;
            }
            chunks.add(new Chunk(chunks.size(), content, lines[cuts[start]], lines[cuts[end] - 1], count, hash(content)));
            if (end == tokens.size()) break;
            int next = Math.max(start + 1, end - overlap);
            while (cuts[next] < 0) next++;
            start = next;
        }
        return chunks;
    }

    // Tokens can end within a multi-byte character. Map only intact UTF-8 and CRLF boundaries.
    private static int[] offsets(String source, IntArrayList tokens) {
        int[] cuts = new int[tokens.size() + 1];
        Arrays.fill(cuts, -1);
        cuts[0] = 0;
        int chars = 0, bytes = 0, boundary = 0;
        var one = new IntArrayList(1);
        for (int i = 0; i < tokens.size(); i++) {
            one.clear();
            one.add(tokens.get(i));
            boundary += TOKENS.decodeBytes(one).length;
            while (bytes < boundary) {
                int cp = source.codePointAt(chars);
                bytes += cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4;
                chars += Character.charCount(cp);
            }
            if (bytes == boundary && !(chars < source.length() && source.charAt(chars - 1) == '\r'
                    && source.charAt(chars) == '\n')) cuts[i + 1] = chars;
        }
        return cuts;
    }

    private int preferredEnd(String source, int[] cuts, int start, int end) {
        int lineEnd = -1;
        for (int i = end; i >= start + size * 3 / 4; i--) {
            int offset = cuts[i];
            if (offset < 1 || !newline(source.charAt(offset - 1))) continue;
            if (lineEnd < 0) lineEnd = i;
            int before = offset - (source.charAt(offset - 1) == '\n' && offset > 1
                    && source.charAt(offset - 2) == '\r' ? 3 : 2);
            if ((before >= 0 && newline(source.charAt(before)))
                    || DECLARATION.matcher(source).region(offset, source.length()).lookingAt()) return i;
        }
        return lineEnd < 0 ? end : lineEnd;
    }

    private static boolean newline(char c) {
        return c == '\n' || c == '\r';
    }

    private static int[] lineNumbers(String source) {
        int[] lines = new int[source.length()];
        int line = 1;
        for (int i = 0; i < lines.length; i++) {
            lines[i] = line;
            char c = source.charAt(i);
            if (c == '\n' || (c == '\r' && !source.startsWith("\r\n", i))) line++;
        }
        return lines;
    }

    private static String hash(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String language(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return switch (name.substring(name.lastIndexOf('.') + 1)) {
            case "java" -> "Java";
            case "ts", "tsx", "cts", "mts" -> "TypeScript";
            case "js", "jsx", "mjs", "cjs" -> "JavaScript";
            case "py", "pyi" -> "Python";
            case "go" -> "Go";
            case "rs" -> "Rust";
            case "kt", "kts" -> "Kotlin";
            case "cs" -> "C#";
            case "cpp", "hpp", "cc", "cxx" -> "C++";
            case "c", "h" -> "C";
            case "rb" -> "Ruby";
            case "sh", "bash", "zsh", "fish" -> "Shell";
            case "md", "mdx" -> "Markdown";
            case "yml", "yaml" -> "YAML";
            case "html", "htm" -> "HTML";
            case "json", "jsonc" -> "JSON";
            case "xml" -> "XML";
            case "sql" -> "SQL";
            case "css" -> "CSS";
            case "dockerfile" -> "Dockerfile";
            case "readme", "license", "changelog", "txt" -> "Text";
            default -> name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "Text";
        };
    }
}
