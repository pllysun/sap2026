package com.sap.service.judger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.dto.judger.ProblemPack;
import com.sap.dto.judger.ProblemSolutionDocument;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the production import validator against every authored language/mode. */
class OjSolutionCorpusTest {
    @TestFactory
    List<DynamicTest> solutionImports() {
        var checks = new ArrayList<DynamicTest>();
        checks.add(DynamicTest.dynamicTest("公开样例与五种语言的参考答案一致", this::publicExample));
        Path manifest = Path.of("../ops/judger/solutions/manifest.json");
        // 私有清单不随仓库分发。显式要求全量验证时，缺少清单也必须失败。
        if (!Files.notExists(manifest) || Boolean.getBoolean("sap.oj.requireFullCorpus")) {
            checks.add(DynamicTest.dynamicTest("完整题库与已验证的参考实现一致",
                    this::everyEditorialMatchesItsActualProblemAndValidatedPrograms));
        }
        return checks;
    }

    @Test
    void shippedEditorialsHaveCompleteSectionsDiagramsAndCommentedPrograms() throws Exception {
        var json = new ObjectMapper();
        int diagrams = 0, programs = 0;
        try (var files = Files.list(Path.of("../ops/judger/solutions/documents"))) {
            var documents = files.filter(f -> f.getFileName().toString().endsWith(".json")).toList();
            assertTrue(documents.size() >= 70, "仓库中应包含已公开的 70 篇题解");
            for (Path file : documents) {
                var doc = json.readValue(file.toFile(), ProblemSolutionDocument.class);
                String slug = doc.getProblemSlug();
                assertEquals(slug + ".json", file.getFileName().toString());
                assertEquals(OjSolutionContent.KEYS, doc.getSections().stream().map(s -> s.getKey()).toList(), slug);
                assertEquals(OjSolutionContent.TITLES, doc.getSections().stream().map(s -> s.getTitle()).toList(), slug);
                assertTrue(doc.getSections().stream().mapToInt(s -> s.getMarkdown().length()).sum() >= 500, slug);
                for (var section : doc.getSections()) {
                    assertFalse(section.getMarkdown().isBlank(), slug);
                    if (section.getDiagram() != null) {
                        assertFalse(section.getDiagram().getCaption().isBlank(), slug);
                        OjSolutionContent.validateSvg(section.getDiagram().getSvg());
                        diagrams++;
                    }
                }
                assertFalse(doc.getCodes().isEmpty(), slug);
                for (var mode : doc.getCodes().values()) {
                    assertEquals(OjSolutionContent.LANGUAGES, mode.keySet(), slug);
                    for (var entry : mode.entrySet()) {
                        var prefix = "python".equals(entry.getKey()) ? "#" : "//";
                        long comments = entry.getValue().lines().map(String::stripLeading)
                                .filter(line -> line.startsWith(prefix) || line.startsWith("/*")).count();
                        assertTrue(comments >= 3, slug + " / " + entry.getKey());
                        programs++;
                    }
                }
            }
        }
        assertTrue(programs >= 440);
        assertTrue(diagrams >= 25);
    }

    private void publicExample() throws Exception {
        var root = Path.of("../standalone-oj/examples/original-sum");
        var json = new ObjectMapper();
        var source = json.readTree(root.resolve("pack.json").toFile());
        var pack = json.treeToValue(source, ProblemPack.class);
        var doc = json.readValue(root.resolve("solution.json").toFile(), ProblemSolutionDocument.class);
        assertEquals(source.required("slug").asText(), doc.getProblemSlug());
        assertEquals(1L, doc.getProblemRevision());
        assertEquals(pack.getTitle(), doc.getTitle());
        OjSolutionContent.validate(doc, pack);
        assertEquals(5, doc.getCodes().values().stream().mapToInt(java.util.Map::size).sum());
        assertTrue(doc.getSections().stream().mapToInt(s -> s.getMarkdown().length()).sum() >= 500);
        var programs = doc.getCodes().values().iterator().next();
        programs.put("python", programs.get("python") + "\nprint(0)\n");
        assertThrows(com.sap.common.BusinessException.class, () -> OjSolutionContent.validate(doc, pack));
    }

    private void everyEditorialMatchesItsActualProblemAndValidatedPrograms()throws Exception{
        var root=Path.of("../ops/judger/solutions");var json=new ObjectMapper();var manifest=json.readTree(root.resolve("manifest.json").toFile());
        int documents=0,programs=0,diagrams=0;
        for(var item:manifest.path("items")){
            String slug=item.path("slug").asText();var source=json.readTree(root.resolve(item.path("source").asText()).toFile());
            var pack=json.treeToValue(source.path("pack"),ProblemPack.class);
            var file=root.resolve(item.path("document").asText());assertTrue(Files.exists(file),slug+" 题解缺失");
            var doc=json.readValue(file.toFile(),ProblemSolutionDocument.class);
            assertEquals(slug,doc.getProblemSlug());assertEquals(source.path("revision").asLong(),doc.getProblemRevision());assertEquals(pack.getTitle(),doc.getTitle());
            assertDoesNotThrow(()->OjSolutionContent.validate(doc,pack),slug+" 无法导入");
            int length=doc.getSections().stream().mapToInt(s->s.getMarkdown().length()).sum();assertTrue(length>=500,slug+" 正文过短");
            for(var mode:doc.getCodes().entrySet())for(var program:mode.getValue().entrySet()){
                String code=program.getValue();long comments=code.lines().filter(line->line.stripLeading().startsWith(program.getKey().equals("python")?"#":"//")||line.stripLeading().startsWith("/*")).count();
                assertTrue(comments>=3,slug+" / "+mode.getKey()+" / "+program.getKey()+" 注释应分布在至少三个位置");programs++;
            }
            diagrams+=doc.getSections().stream().filter(s->s.getDiagram()!=null).count();documents++;
        }
        assertEquals(75,documents);assertEquals(465,programs);assertTrue(diagrams>=25,"复杂过程需要具体图解");
    }
}
