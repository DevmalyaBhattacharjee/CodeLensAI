package com.codelensai.backend.services.indexing;

import static org.junit.jupiter.api.Assertions.*;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.EncodingType;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CodeChunkingServiceTests {
    private final CodeChunkingService chunker = new CodeChunkingService(800, 100);

    @Test
    void emptyAndWhitespace() {
        assertTrue(chunker.split("").isEmpty());
        assertEquals(" \n\t", chunker.split(" \n\t").getFirst().content());
        assertThrows(IllegalArgumentException.class, () -> new CodeChunkingService(10, 10));
    }

    @Test
    void preservesSpecialTextAndLineEndings() {
        String source = "abc\r\n\rline3\n<|endoftext|>\n";
        var chunk = chunker.split(source).getFirst();
        assertEquals(source, chunk.content());
        assertEquals(1, chunk.startLine());
        assertEquals(4, chunk.endLine());
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                chunker.split("abc").getFirst().hash());
    }

    @Test
    void exactOverlapForLongSingleTokenWords() {
        var chunks = chunker.split(" hello".repeat(1600));
        assertEquals(3, chunks.size());
        assertEquals(800, chunks.getFirst().tokenCount());
        assertEquals(800, chunks.get(1).tokenCount());
        assertEquals(200, chunks.getLast().tokenCount());
        assertEquals(1, chunks.getLast().startLine());
        assertEquals(1, chunks.getLast().endLine());
        assertEquals(2, chunks.getLast().index());
    }

    @Test
    void prefersBlankLinesAndRetainsLineNumbersAcrossOverlap() {
        var result = new CodeChunkingService(40, 6).split("x\n".repeat(16) + "\n" + "y\n".repeat(35));
        assertTrue(result.getFirst().content().endsWith("\n\n"));
        assertEquals(17, result.getFirst().endLine());
        assertTrue(result.get(1).startLine() < 17);
        assertEquals(52, result.getLast().endLine());
        assertTrue(result.get(1).content().startsWith("x\n"));
    }

    @Test
    void longUnicodeLinesAreLosslessAndDoNotSplitCrLf() {
        var encoder = Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
        String source = "\u6f22\u5b57\ud83d\ude00e\u0301".repeat(800) + "\r\n" + "foo\r\n".repeat(150);
        var chunks = new CodeChunkingService(53, 0).split(source);
        assertEquals(source, chunks.stream().map(CodeChunkingService.Chunk::content).collect(Collectors.joining()));
        int first = 1;
        for (var chunk : chunks) {
            assertEquals(first, chunk.startLine());
            assertFalse(chunk.content().endsWith("\r"));
            assertFalse(Character.isLowSurrogate(chunk.content().charAt(0)));
            assertEquals(encoder.countTokensOrdinary(chunk.content()), chunk.tokenCount());
            assertTrue(chunk.tokenCount() <= 53);
            first += (int) chunk.content().chars().filter(c -> c == '\n').count();
            assertEquals(chunk.content().endsWith("\n") ? first - 1 : first, chunk.endLine());
        }
    }

    @Test
    void recognizesDifferentLanguages() {
        assertEquals("Python", CodeChunkingService.language("src/code.py"));
        assertEquals("TypeScript", CodeChunkingService.language("src/page.TSX"));
        assertEquals("Markdown", CodeChunkingService.language("README.md"));
        assertEquals("Dockerfile", CodeChunkingService.language("docker/Dockerfile"));
    }
}
