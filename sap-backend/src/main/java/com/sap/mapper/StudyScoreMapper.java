package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.StudyScore;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Set;

@Mapper
public interface StudyScoreMapper extends BaseMapper<StudyScore> {
    record WeekStats(int week, int scoredCount, double averageScore) {}
    record Standing(Long activityId, Long userId, int totalScore, int placing, int participants) {}
    record PersonalRank(Long activityId, long placing, int participants) {}

    @Select("""
            SELECT week, COUNT(*) AS scored_count, AVG(score) AS average_score FROM study_score
            WHERE activity_id = #{activityId} GROUP BY week
            """)
    List<WeekStats> statsByWeek(@Param("activityId") Long activityId);

    // 并列排名 1、1、3。仅在分页排序时按用户 ID 稳定打破平局。
    String STANDINGS = """
            SELECT activity_id, member_user_id AS user_id, SUM(score) AS total_score,
                   RANK() OVER (PARTITION BY activity_id ORDER BY SUM(score) DESC) AS placing,
                   COUNT(*) OVER (PARTITION BY activity_id) AS participants
            FROM study_score
            """;

    @Select(STANDINGS + """
            WHERE activity_id = #{activityId}
            GROUP BY activity_id, member_user_id
            ORDER BY total_score DESC, user_id ASC LIMIT #{size} OFFSET #{offset}
            """)
    List<Standing> rankingPage(@Param("activityId") Long activityId, @Param("offset") long offset, @Param("size") int size);

    @Select("SELECT COUNT(DISTINCT member_user_id) FROM study_score WHERE activity_id = #{activityId}")
    int countParticipants(@Param("activityId") Long activityId);

    // 外层按活动取当前用户的排名，不把其他人的成绩传到应用层。未评分者沿用排在已评分者之后的规则。
    @Select("""
            <script>
            SELECT activity_id,
                   COALESCE(MAX(CASE WHEN user_id = #{userId} THEN placing END), COUNT(*) + 1) AS placing,
                   COUNT(*) AS participants
            FROM (
            """ + STANDINGS + """
                WHERE activity_id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
                GROUP BY activity_id, member_user_id
            ) standings
            GROUP BY activity_id
            </script>
            """)
    List<PersonalRank> personalRanks(@Param("ids") Set<Long> ids, @Param("userId") Long userId);
}
