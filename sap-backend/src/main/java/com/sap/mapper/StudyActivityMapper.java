package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.StudyActivity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface StudyActivityMapper extends BaseMapper<StudyActivity> {
    /** 事务内先锁活动，再读写本周成员、作业或分数，避免并发推进和评分后换文件。 */
    @Select("SELECT * FROM study_activity WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    StudyActivity lock(@Param("id") Long id);

    @Select("""
            SELECT a.* FROM study_activity a
            WHERE a.status = 1 AND a.deleted = 0 AND EXISTS (
                SELECT 1 FROM study_material h
                WHERE h.activity_id = a.id AND h.week = a.current_week + 1
                  AND h.file_type = 1 AND h.publish_time <= #{now}
            )
            ORDER BY a.id FOR UPDATE
            """)
    List<StudyActivity> lockDueActivities(@Param("now") LocalDateTime now);
}
