package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.JoinManager;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Set;

@Mapper
public interface JoinManagerMapper extends BaseMapper<JoinManager> {
    @Insert("""
            <script>
            INSERT INTO join_manager (user_id, grade, created_at) VALUES
            <foreach collection="ids" item="id" separator=",">
                (#{id}, #{grade}, CURRENT_TIMESTAMP)
            </foreach>
            </script>
            """)
    int insertManagers(@Param("ids") Set<Long> ids, @Param("grade") String grade);
}
