package com.sap.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sap.entity.JoinApplication;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface JoinApplicationMapper extends BaseMapper<JoinApplication> {
    record ManagerCount(Long managerId, long pendingCount) {}

    @Select("""
            <script>
            SELECT manager_id, COUNT(*) AS pending_count FROM join_application
            WHERE status != 2 AND manager_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY manager_id
            </script>
            """)
    List<ManagerCount> pendingCounts(@Param("ids") List<Long> ids);
}
