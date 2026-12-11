package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.StudyMaterial;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface StudyMaterialMapper extends BaseMapper<StudyMaterial> {
    @Select("""
            SELECT DISTINCT h.week FROM study_material h
            JOIN study_member m ON m.activity_id=h.activity_id AND m.week=h.week
                AND m.user_id=#{userId} AND m.deleted=0
            WHERE h.activity_id=#{activityId} AND h.file_type=1 AND h.week < #{currentWeek}
              AND (h.oj_set_id IS NULL OR TRIM(h.file_url) <> '')
              AND (h.publish_time IS NULL OR h.publish_time <= #{now})
              AND NOT EXISTS (SELECT 1 FROM study_material f WHERE f.activity_id=h.activity_id
                  AND f.week=h.week AND f.file_type=2 AND f.user_id=m.user_id)
              AND NOT EXISTS (SELECT 1 FROM study_score s WHERE s.activity_id=h.activity_id
                  AND s.week=h.week AND s.member_user_id=m.user_id)
            ORDER BY h.week
            """)
    List<Integer> lateSubmissionWeeks(@Param("activityId") Long activityId, @Param("userId") Long userId,
                                      @Param("currentWeek") Integer currentWeek, @Param("now") LocalDateTime now);
}
