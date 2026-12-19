package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.StudyMember;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface StudyMemberMapper extends BaseMapper<StudyMember> {
    record ActivityCount(Long activityId, long memberCount) {}
    record WeekCount(int week, long memberCount) {}

    @Select("""
            SELECT m.activity_id, COUNT(*) AS member_count
            FROM study_member m JOIN study_activity a
              ON m.activity_id = a.id AND m.week = a.current_week
            WHERE m.deleted = 0 AND a.deleted = 0
            GROUP BY m.activity_id
            """)
    List<ActivityCount> countCurrentMembers();

    @Select("""
            SELECT week, COUNT(*) AS member_count FROM study_member
            WHERE activity_id = #{activityId} AND deleted = 0 GROUP BY week
            """)
    List<WeekCount> countByWeek(@Param("activityId") Long activityId);

    @Select("""
            <script>
            SELECT m.activity_id, m.user_id FROM study_member m JOIN study_activity a
              ON m.activity_id = a.id AND m.week = a.current_week
            WHERE m.deleted = 0 AND a.deleted = 0 AND m.activity_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<StudyMember> currentRosters(@Param("ids") List<Long> ids);

    @Insert("""
            <script>
            INSERT INTO study_member (activity_id, week, user_id, leader_id, created_at, deleted) VALUES
            <foreach collection="members" item="m" separator=",">
              (#{m.activityId}, #{m.week}, #{m.userId}, #{m.leaderId,jdbcType=BIGINT}, CURRENT_TIMESTAMP, 0)
            </foreach>
            </script>
            """)
    int insertMembers(@Param("members") List<StudyMember> members);

    @Update("""
            <script>
            UPDATE study_member SET leader_id = CASE id
            <foreach collection="members" item="m">
              WHEN #{m.id} THEN #{m.leaderId,jdbcType=BIGINT}
            </foreach>
            END WHERE deleted = 0 AND id IN
            <foreach collection="members" item="m" open="(" separator="," close=")">#{m.id}</foreach>
            </script>
            """)
    int updateLeaders(@Param("members") List<StudyMember> members);
}
