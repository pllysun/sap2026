#!/usr/bin/env bash
# 只启动本地已构建的镜像。全新匿名卷和随机凭据仅用于本次验收。
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
container=
cleanup() {
    rm -f "$tmp/data.sql"
    rmdir "$tmp"
    if [[ -n "$container" ]]; then docker rm -fv "$container" >/dev/null; fi
}
trap cleanup EXIT

export JW_AES_KEY SAP_BOOTSTRAP_ADMIN_PASSWORD STUDENT_PASSWORD
JW_AES_KEY=$(openssl rand -hex 16)
SAP_BOOTSTRAP_ADMIN_PASSWORD=$(openssl rand -hex 16)
STUDENT_PASSWORD=$(openssl rand -hex 16)
hash=$(python3 -c 'import bcrypt, os; print(bcrypt.hashpw(os.environ["STUDENT_PASSWORD"].encode(), bcrypt.gensalt()).decode())')

# Hibernate 建表后写入一名成员、一个活动和一份公开题单。周作业由浏览器布置。
cat > "$tmp/data.sql" <<SQL
INSERT INTO sys_user (id, student_id, password, name, nickname, qq, grade, created_at)
VALUES (5601, '2026000056', '$hash', '测试成员', '测试成员', '10056', '2026', CURRENT_TIMESTAMP);
INSERT INTO sys_user_role (user_id, role_code) VALUES (5601, 3);
INSERT INTO study_activity (id, grade, seq_num, title, created_at)
VALUES (56, '2026', 1, 'Docker 验收小组', CURRENT_TIMESTAMP);
INSERT INTO study_member (activity_id, user_id, week) VALUES (56, 5601, 1);
INSERT INTO oj_problem_set (id, name, mode, status, access_type, languages_json, revision)
VALUES (56, '加法练习', 'PRACTICE', 'PUBLISHED', 'PUBLIC', '["JAVA"]', 1);
INSERT INTO oj_problem_set_item (problem_set_id, problem_id, sort_order, title, difficulty,
    modes_json, tags_json, revision, validation_signature, active)
VALUES (56, 1, 1, '两个整数求和', 'EASY', '["STDIO"]', '[]', 1, 'local-sum', TRUE);
SQL
chmod 644 "$tmp/data.sql"
container=$(docker create --pull=never --dns=127.0.0.1 -p 127.0.0.1::80 \
    --health-interval=3s --health-start-period=90s \
    -e JW_AES_KEY -e SAP_BOOTSTRAP_ADMIN_ACCOUNT=2026000001 -e SAP_BOOTSTRAP_ADMIN_PASSWORD \
    -e SPRING_JPA_DEFER_DATASOURCE_INITIALIZATION=true -e SPRING_SQL_INIT_MODE=always \
    -e SPRING_SQL_INIT_DATA_LOCATIONS=file:/tmp/data.sql -e JUDGER_ENABLED=false \
    "${1:-sap56:local}")
docker cp "$tmp/data.sql" "$container:/tmp/data.sql"
docker start "$container" >/dev/null
address=$(docker port "$container" 80/tcp)
for attempt in {1..90}; do
    if [[ $(docker inspect -f '{{.State.Health.Status}}' "$container") == healthy ]]; then
        echo "Docker healthy · http://$address"
        node check.cjs "$address"
        exit 0
    fi
    [[ $(docker inspect -f '{{.State.Running}}' "$container") == true ]] || break
    sleep 1
done
echo '应用未就绪' >&2
docker logs --tail 60 "$container" >&2
exit 1
