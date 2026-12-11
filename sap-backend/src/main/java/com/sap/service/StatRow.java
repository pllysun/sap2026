package com.sap.service;

import java.util.Map;

/** 规范化不同 JDBC 驱动返回的聚合列。 */
final class StatRow {
    private StatRow() {}

    static long toLong(Object o) {
        if (o instanceof Number n) return n.longValue();
        if (o == null) return 0L;
        try { return Long.parseLong(o.toString()); } catch (Exception e) { return 0L; }
    }

    /** 大小写无关地从结果 Map 取值，兼容不同数据库的列标签大小写。 */
    static Object ci(Map<String, Object> row, String key) {
        if (row == null) return null;
        Object v = row.get(key);
        if (v != null || row.containsKey(key)) return v;
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) return e.getValue();
        }
        return null;
    }
}
