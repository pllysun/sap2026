-- d1081c5 版本的 sap-backend/src/main/resources/sql/init.sql，第 11 至 15 张表。
-- 11. 学习小组活动表
CREATE TABLE IF NOT EXISTS study_activity (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    grade VARCHAR(10) NOT NULL COMMENT '年级',
    seq_num INT NOT NULL COMMENT '活动次数',
    current_week INT DEFAULT 1 COMMENT '当前周期',
    total_weeks INT DEFAULT 4 COMMENT '总周期数',
    title VARCHAR(200) COMMENT '活动标题',
    status TINYINT DEFAULT 1 COMMENT '0关闭 1进行中',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT DEFAULT 0 COMMENT '逻辑删除',
    UNIQUE KEY uk_grade_seq (grade, seq_num),
    INDEX idx_grade (grade)
) COMMENT '学习小组活动表';

-- 12. 学习小组负责人表
CREATE TABLE IF NOT EXISTS study_leader (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    activity_id BIGINT NOT NULL COMMENT '学习活动ID',
    user_id BIGINT NOT NULL COMMENT '负责人用户ID',
    student_id VARCHAR(20) NOT NULL COMMENT '负责人学号',
    deleted TINYINT DEFAULT 0 COMMENT '逻辑删除',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_activity_id (activity_id)
) COMMENT '学习小组负责人表';

-- 13. 学习成员表
CREATE TABLE IF NOT EXISTS study_member (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    activity_id BIGINT NOT NULL COMMENT '学习活动ID',
    user_id BIGINT NOT NULL COMMENT '成员用户ID',
    leader_id BIGINT COMMENT '分配的负责人ID',
    week INT NOT NULL COMMENT '所属周期',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT DEFAULT 0 COMMENT '逻辑删除',
    INDEX idx_activity_id (activity_id),
    INDEX idx_leader_id (leader_id)
) COMMENT '学习成员表';

-- 14. 学习评分表
CREATE TABLE IF NOT EXISTS study_score (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    activity_id BIGINT NOT NULL COMMENT '学习活动ID',
    week INT NOT NULL COMMENT '周期',
    member_user_id BIGINT NOT NULL COMMENT '被评分成员ID',
    leader_user_id BIGINT NOT NULL COMMENT '评分负责人ID',
    score INT NOT NULL COMMENT '分数 1-10',
    comment VARCHAR(1000) NOT NULL COMMENT '评语',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_activity_week_member (activity_id, week, member_user_id),
    INDEX idx_activity_id (activity_id)
) COMMENT '学习评分表';

-- 15. 学习资料上传表
CREATE TABLE IF NOT EXISTS study_material (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    activity_id BIGINT NOT NULL COMMENT '学习活动ID',
    week INT NOT NULL COMMENT '周期',
    user_id BIGINT NOT NULL COMMENT '上传者ID',
    file_type TINYINT NOT NULL COMMENT '0学习资料 1作业',
    file_name VARCHAR(255) NOT NULL COMMENT '文件名',
    file_url VARCHAR(500) NOT NULL COMMENT '文件地址',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_activity_week (activity_id, week)
) COMMENT '学习资料上传表';

INSERT INTO study_activity(id,grade,seq_num,current_week) VALUES (1,'2025',1,1);
INSERT INTO study_leader(id,activity_id,user_id,student_id) VALUES (1,1,90,'L90'), (2,1,91,'L91');
INSERT INTO study_member(activity_id,week,user_id,leader_id) VALUES (1,1,10,1), (1,1,11,2), (1,1,12,1);
INSERT INTO study_material(activity_id,week,user_id,file_type,file_name,file_url) VALUES
 (1,1,90,1,'旧作业.pdf','https://files.example.test/task.pdf'),
 (1,1,10,2,'解答.pdf','https://files.example.test/answer.pdf');
INSERT INTO study_score(activity_id,week,member_user_id,leader_user_id,score,comment) VALUES
 (1,1,10,90,4,'历史评语');
