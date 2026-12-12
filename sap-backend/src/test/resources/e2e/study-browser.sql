INSERT INTO study_member(activity_id,week,user_id,deleted,created_at) VALUES
  (501,1,502,0,CURRENT_TIMESTAMP), (501,2,502,0,CURRENT_TIMESTAMP),
  (501,3,502,0,CURRENT_TIMESTAMP), (501,4,502,0,CURRENT_TIMESTAMP),
  (501,1,503,0,CURRENT_TIMESTAMP), (501,2,503,0,CURRENT_TIMESTAMP),
  (501,3,503,0,CURRENT_TIMESTAMP), (501,4,503,0,CURRENT_TIMESTAMP);

-- Legacy attachment created before OJ associations were supported.
INSERT INTO study_material(activity_id,week,file_type,user_id,title,file_name,file_url,created_at)
VALUES (501,1,1,501,'历史附件作业','legacy.md','https://study-fixtures.invalid/uploads/legacy.md',CURRENT_TIMESTAMP);

INSERT INTO oj_problem(id,slug,title,difficulty,status,revision) VALUES
  (501,'study-e2e-one','回归题一','EASY','PUBLISHED',1),
  (502,'study-e2e-two','回归题二','EASY','PUBLISHED',1),
  (503,'study-e2e-cancelled','作废的回归题','EASY','PUBLISHED',1);

-- All four disallowed sets match the search keyword and have an active item.
-- The unrelated published practice detects a name filter that silently ignores the search.
INSERT INTO oj_problem_set(id,name,mode,status,access_type,languages_json,students_json,revision,public_code) VALUES
  (501,'回归入门 · 公开练习','PRACTICE','PUBLISHED','PUBLIC','["PYTHON"]','[]',1,FALSE),
  (502,'回归入门 · 比赛','CONTEST','PUBLISHED','PUBLIC','["PYTHON"]','[]',1,FALSE),
  (503,'回归入门 · 草稿','PRACTICE','DRAFT','PUBLIC','["PYTHON"]','[]',1,FALSE),
  (504,'回归入门 · 已归档','PRACTICE','ARCHIVED','PUBLIC','["PYTHON"]','[]',1,FALSE),
  (505,'回归入门 · 白名单','PRACTICE','PUBLISHED','WHITELIST','["PYTHON"]','["study-e2e-peer"]',1,FALSE),
  (506,'其它公开练习','PRACTICE','PUBLISHED','PUBLIC','["PYTHON"]','[]',1,FALSE);

INSERT INTO oj_problem_set_item
  (id,problem_set_id,problem_id,sort_order,title,difficulty,tags_json,modes_json,revision,validation_signature,active)
VALUES
  (501,501,501,1,'回归题一','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE),
  (502,501,502,2,'回归题二','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE),
  (503,501,503,3,'作废的回归题','EASY','[]','["STDIO"]',1,'study-browser-v1',FALSE),
  (504,502,501,1,'回归题一','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE),
  (505,503,501,1,'回归题一','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE),
  (506,504,501,1,'回归题一','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE),
  (507,505,501,1,'回归题一','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE),
  (508,506,501,1,'回归题一','EASY','[]','["STDIO"]',1,'study-browser-v1',TRUE);

-- Another member already passed one problem. The browser's student account has no submissions.
INSERT INTO oj_submission
  (user_id,problem_id,problem_set_id,problem_set_item_id,accepted_at,revision,validation_signature,kind,language,mode,status,snapshot_json,created_at)
VALUES (503,501,501,501,1700000000000,1,'study-browser-v1','SUBMIT','PYTHON','STDIO','AC','{"pack":{},"languages":["PYTHON"],"signature":"study-browser-v1"}',CURRENT_TIMESTAMP);
