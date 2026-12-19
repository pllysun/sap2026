package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.StudyLeader;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface StudyLeaderMapper extends BaseMapper<StudyLeader> {
    @Insert("""
            <script>
            INSERT INTO study_leader (activity_id, user_id, student_id, created_at, deleted) VALUES
            <foreach collection="leaders" item="l" separator=",">
              (#{l.activityId}, #{l.userId}, #{l.studentId}, CURRENT_TIMESTAMP, 0)
            </foreach>
            </script>
            """)
    int insertLeaders(@Param("leaders") List<StudyLeader> leaders);

    @Select("SELECT * FROM study_leader WHERE id = #{id} AND deleted = 1")
    StudyLeader findDeleted(@Param("id") Long id);

    @Update("UPDATE study_leader SET deleted = 0 WHERE id = #{id} AND deleted = 1")
    int restore(@Param("id") Long id);
}
