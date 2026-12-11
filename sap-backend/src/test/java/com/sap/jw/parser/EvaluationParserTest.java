package com.sap.jw.parser;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationParserTest {
    private final EvaluationParser parser = new EvaluationParser();

    @Test void keepsRoundOrderAndUniqueEvaluationTypes() {
        var rounds = parser.parseRounds("""
                <a href="xspj_list.do?xnxq01id=S">无批次</a>
                <a href="xspj_list.do?xnxq01id=S&pj0502id=2">进入评价</a>
                <a href="xspj_list.do?xnxq01id=S&pj0502id=2&pj01id=a">理论</a>
                <a href="xspj_list.do?xnxq01id=S&pj0502id=2&pj01id=a">重复</a>
                <a href="xspj_list.do?xnxq01id=S&pj0502id=2&pj01id=b">实践</a>
                <a href="xspj_list.do?xnxq01id=F&pj0502id=2&pj01id=b">实践</a>
                """);
        assertEquals(List.of("S","F"), rounds.stream().map(r -> r.term).toList());
        assertEquals(2, rounds.getFirst().types.size());
        assertArrayEquals(new String[]{"a","理论"}, rounds.getFirst().types.getFirst());
        assertArrayEquals(new String[]{"b","实践"}, rounds.getFirst().types.getLast());
        assertEquals(1, rounds.getLast().types.size());
    }

    @Test void distinguishesDraftFromSubmittedEvaluationAndUnescapesParameters() {
        var tasks = parser.parseTasks("""
                <table><tr><th>教师</th></tr>
                <tr><td>1</td><td>T1</td><td>李老师</td><td>数学系</td><td>理论</td>
                <td></td><td>是</td><td>否</td>
                <td><a onclick="openWindow('xspj_edit.do?jx0404id=1&amp;zpf=86')">修改</a></td></tr>
                <tr><td><a onclick="openWindow('xspj_edit.do?type=view&amp;zpf=')">查看</a></td></tr>
                <tr><td><a onclick="openWindow('xspj_edit.do?type=edit')">未评</a></td></tr></table>
                """, "春", "");
        assertEquals(3, tasks.size());
        var draft = tasks.getFirst();
        assertEquals("李老师", draft.getTeacher());
        assertEquals("理论", draft.getTypeName());
        assertEquals("1", draft.getJx0404id());
        assertEquals("86", draft.getScore());
        assertTrue(draft.isEvaluated());
        assertFalse(draft.isSubmitted());
        assertTrue(tasks.get(1).isSubmitted());
        assertNull(tasks.get(1).getScore());
        assertFalse(tasks.getLast().isEvaluated());
    }

    @Test void formKeepsRepeatedFieldsAndOptionOrderWithoutInventingMissingScores() {
        var form = parser.parseForm("""
                <form action="/save">
                <input type="hidden" name="pj06xh" value="1"><input name="pj06xh" value="2">
                <input name="pj0601fz_1_a" value="3.5"><input name="pj0601fz_1_b" value="未知">
                <input type="radio" name="pj0601id_1" value="a"><input type="radio" name="pj0601id_1" value="b">
                <input type="radio" name="unrelated" value="x"><input type="submit" name="save"><input>
                </form>
                """);
        assertEquals("/save", form.saveAction);
        assertEquals(4, form.hidden.size());
        assertArrayEquals(new String[]{"pj06xh","2"}, form.hidden.get(1));
        assertEquals(Map.of("1", List.of("a","b")), form.radios);
        assertEquals(Map.of("1|a",3.5), form.fz);
        assertTrue(parser.parseForm("<p>暂未开放</p>").radios.isEmpty());
    }
}
