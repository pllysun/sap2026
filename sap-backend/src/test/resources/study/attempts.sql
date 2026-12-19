INSERT INTO oj_problem_set(id,name,status,mode,access_type) VALUES
 (7,'数组入门','PUBLISHED','PRACTICE','PUBLIC'), (8,'其他题单','PUBLISHED','PRACTICE','PUBLIC');
INSERT INTO oj_problem_set_item(id,problem_set_id,problem_id,active,revision,validation_signature,modes_json) VALUES
 (71,7,1,TRUE,2,'v2','["STDIO"]'), (72,7,2,TRUE,2,'v2','["STDIO"]'),
 (73,7,3,FALSE,2,'v2','["STDIO"]'), (82,8,2,TRUE,2,'v2','["STDIO"]');

-- 布置前已有的两次通过、两次 WA、一次 CE，另有其他负责人名下的提交。
INSERT INTO oj_submission(user_id,problem_set_id,problem_set_item_id,revision,validation_signature,mode,status,kind,accepted_at) VALUES
 (10,7,71,2,'v2','STDIO','AC','SUBMIT',1), (10,7,71,2,'v2','STDIO','AC','SUBMIT',2),
 (10,7,72,2,'v2','STDIO','WA','SUBMIT',3), (10,7,72,2,'v2','STDIO','WA','SUBMIT',4),
 (10,7,72,2,'v2','STDIO','CE','SUBMIT',5), (11,7,72,2,'v2','STDIO','RE','SUBMIT',6);

-- 以下均不计入进度。依次为试跑、作废、旧版本、签名不符、模式不符、未受理、其他题单、散题。
INSERT INTO oj_submission(user_id,problem_set_id,problem_set_item_id,revision,validation_signature,mode,status,kind,accepted_at) VALUES
 (10,7,72,2,'v2','STDIO','AC','RUN',7), (10,7,73,2,'v2','STDIO','AC','SUBMIT',8),
 (10,7,72,1,'v2','STDIO','AC','SUBMIT',9), (10,7,72,2,'v1','STDIO','AC','SUBMIT',10),
 (10,7,72,2,'v2','FUNCTION','AC','SUBMIT',11), (10,7,72,2,'v2','STDIO','AC','SUBMIT',NULL),
 (10,8,82,2,'v2','STDIO','AC','SUBMIT',12), (10,NULL,NULL,2,'v2','STDIO','AC','SUBMIT',13);
