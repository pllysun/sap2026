package com.sap.service;

import com.alibaba.fastjson2.JSON;
import com.sap.common.BusinessException;
import com.sap.entity.StudyMaterial;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/** 周作业只保存题单关联。按当前有效题目和正式提交统计，独立于学习小组评分。 */
@Service
@Transactional(readOnly = true)
public class StudyOjService {
    @Autowired(required = false)
    private Clock clock = Clock.systemDefaultZone();

    private static final String PUBLIC_PRACTICE =
            "s.status='PUBLISHED' AND s.access_type='PUBLIC' AND s.mode='PRACTICE'";
    private static final String LIST_SETS = """
            SELECT s.id, s.name, COUNT(i.id) AS total
              FROM oj_problem_set s
              JOIN oj_problem_set_item i ON i.problem_set_id=s.id AND i.active=TRUE
             WHERE """ + " " + PUBLIC_PRACTICE;
    private static final Set<String> FAILURES = Set.of("CE", "WA", "RE", "TLE", "MLE", "OLE");
    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate named;

    public StudyOjService(JdbcTemplate db) {
        this.db = db;
        this.named = new NamedParameterJdbcTemplate(db);
    }

    public List<Map<String, Object>> search(String keyword) {
        String filter = keyword == null ? "" : keyword.strip();
        return db.query(LIST_SETS + """
                 AND LOCATE(LOWER(?), LOWER(s.name)) > 0
                 GROUP BY s.id,s.name ORDER BY s.id DESC LIMIT 50
                """, (rs, n) -> Map.of("id", rs.getLong("id"), "name", rs.getString("name"),
                "total", rs.getInt("total")), filter);
    }

    /** 在上传事务里锁题单，和归档、变更参与范围等操作串行。 */
    @Transactional
    public void requireBindable(long setId) {
        List<Long> ids = db.queryForList("SELECT s.id FROM oj_problem_set s WHERE s.id=? AND "
                + PUBLIC_PRACTICE + """
                 AND EXISTS (SELECT 1 FROM oj_problem_set_item i WHERE i.problem_set_id=s.id AND i.active=TRUE)
                 FOR UPDATE
                """, Long.class, setId);
        if (ids.isEmpty()) throw new BusinessException("请重新选择已发布且含有效题目的公开练习题单");
    }

    Map<Long, String> names(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, String> names = new HashMap<>();
        named.query(LIST_SETS + " AND s.id IN (:ids) GROUP BY s.id,s.name", Map.of("ids", ids),
                rs -> { names.put(rs.getLong("id"), rs.getString("name")); });
        return names;
    }

    public Map<String, Object> mine(StudyMaterial task, long userId) {
        if (task.getOjSetId() == null || !published(task.getPublishTime())) return null;
        Integer count = db.queryForObject("""
                SELECT COUNT(*) FROM study_member
                WHERE activity_id=? AND week=? AND user_id=? AND deleted=0
                """, Integer.class, task.getActivityId(), task.getWeek(), userId);
        if (count == null || count == 0) return null;
        return progress(task.getOjSetId(), List.of(new Member(userId, "")), true);
    }

    public Map<String, Object> group(long activityId, int week, long viewer, boolean admin) {
        if (week < 1) throw new BusinessException("周期不合法");
        if (!admin) {
            Integer count = db.queryForObject("""
                    SELECT COUNT(*) FROM study_leader WHERE activity_id=? AND user_id=? AND deleted=0
                    """, Integer.class, activityId, viewer);
            if (count == null || count == 0) throw new BusinessException(403, "仅活动负责人可查看成员进度");
        }
        List<Long> sets = db.queryForList("""
                SELECT h.oj_set_id FROM study_material h
                JOIN study_activity a ON a.id=h.activity_id AND a.deleted=0
                WHERE h.activity_id=? AND h.week=? AND h.file_type=1 AND h.oj_set_id IS NOT NULL
                  AND (h.publish_time IS NULL OR h.publish_time<=?)
                ORDER BY h.id DESC LIMIT 1
                """, Long.class, activityId, week, LocalDateTime.now(clock));
        if (sets.isEmpty()) return null;

        List<Member> members = db.query("""
                SELECT DISTINCT m.user_id, u.name FROM study_member m
                JOIN sys_user u ON u.id=m.user_id
                WHERE m.activity_id=? AND m.week=? AND m.deleted=0
                  AND (? OR EXISTS (SELECT 1 FROM study_leader l
                       WHERE l.id=m.leader_id AND l.activity_id=m.activity_id AND l.deleted=0 AND l.user_id=?))
                ORDER BY m.user_id
                """, (rs, n) -> new Member(rs.getLong("user_id"), rs.getString("name")),
                activityId, week, admin, viewer);
        return progress(sets.getFirst(), members, false);
    }

    private boolean published(LocalDateTime time) {
        return time == null || !time.isAfter(LocalDateTime.now(clock));
    }

    private record Member(long id, String name) {}

    private static class Stats {
        final Set<Long> solved = new HashSet<>();
        final Map<String, Long> errors = new TreeMap<>();
        long submissions;

        void add(long itemId, String status, long attempts) {
            submissions += attempts;
            if ("AC".equals(status)) solved.add(itemId);
            if (status != null && FAILURES.contains(status)) errors.merge(status, attempts, Long::sum);
        }

        Map<String, Object> values() {
            return Map.of("solved", solved.size(), "submissions", submissions, "errors", errors);
        }
    }

    private Map<String, Object> progress(long setId, List<Member> members, boolean personal) {
        var sets = db.query(LIST_SETS + " AND s.id=? GROUP BY s.id,s.name",
                (rs, n) -> Map.<String,Object>of("available", true, "setId", setId,
                        "setName", rs.getString("name"), "total", rs.getInt("total")), setId);
        if (sets.isEmpty()) return Map.of("available", false);
        Map<String, Object> result = new LinkedHashMap<>(sets.getFirst());
        Map<Long, Stats> byUser = new HashMap<>();
        for (Member m : members) byUser.put(m.id(), new Stats());
        if (!members.isEmpty()) {
            // 与题单成绩的有效性规则对齐。按题目、模式、结果聚合，避免拉取历史代码及逐成员查询。
            named.query("""
                    SELECT j.user_id, i.id, j.mode, i.modes_json, j.status, COUNT(*) AS attempts
                    FROM oj_submission j
                    JOIN oj_problem_set_item i ON i.problem_set_id=j.problem_set_id
                      AND i.id=j.problem_set_item_id AND i.active=TRUE AND i.revision=j.revision
                      AND i.validation_signature=j.validation_signature
                    WHERE j.problem_set_id=:set AND j.user_id IN (:users)
                      AND j.kind='SUBMIT' AND j.accepted_at IS NOT NULL
                    GROUP BY j.user_id, i.id, j.mode, i.modes_json, j.status
                    """, Map.of("set", setId, "users", byUser.keySet()), rs -> {
                String modes = rs.getString("modes_json");
                if (modes != null && JSON.parseArray(modes, String.class).contains(rs.getString("mode"))) {
                    byUser.get(rs.getLong("user_id")).add(rs.getLong("id"),
                            rs.getString("status"), rs.getLong("attempts"));
                }
            });
        }
        if (personal) {
            result.putAll(byUser.get(members.getFirst().id()).values());
        } else {
            result.put("members", members.stream().map(member -> {
                var row = new LinkedHashMap<>(byUser.get(member.id()).values());
                row.put("userId", member.id());
                row.put("userName", member.name());
                return row;
            }).toList());
        }
        return result;
    }
}
