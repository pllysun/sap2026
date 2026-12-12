package com.sap.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.sap.common.BusinessException;
import com.sap.entity.*;
import com.sap.mapper.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class StudyService {
    @Autowired(required = false)
    private Clock clock = Clock.systemDefaultZone();

    @Autowired
    private com.sap.service.mail.EmailBusinessHooks emailHooks;

    @Autowired private StudyActivityMapper studyActivityMapper;
    @Autowired private StudyLeaderMapper studyLeaderMapper;
    @Autowired private StudyMemberMapper studyMemberMapper;
    @Autowired private StudyScoreMapper studyScoreMapper;
    @Autowired private StudyMaterialMapper studyMaterialMapper;
    @Autowired private TermMapper termMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private SettingMapper settingMapper;
    @Autowired private PositionMapper positionMapper;
    @Autowired private CacheService cacheService;
    @Autowired private HomeworkPreviewService homeworkPreviewService;
    @Autowired private StudyOjService studyOjService;

    // ============= 学习活动 =============

    public List<StudyActivity> listActivities(String grade) {
        LambdaQueryWrapper<StudyActivity> wrapper = new LambdaQueryWrapper<>();
        if (grade != null && !grade.isEmpty()) {
            wrapper.eq(StudyActivity::getGrade, grade);
        }
        wrapper.orderByDesc(StudyActivity::getSeqNum);
        return studyActivityMapper.selectList(wrapper);
    }

    /**
     * 获取学习活动表中所有不重复的年份（降序）
     */
    public List<String> getStudyActivityYears() {
        List<StudyActivity> all = studyActivityMapper.selectList(
                new LambdaQueryWrapper<StudyActivity>().select(StudyActivity::getGrade).groupBy(StudyActivity::getGrade)
        );
        return all.stream().map(StudyActivity::getGrade).sorted(Comparator.reverseOrder()).collect(Collectors.toList());
    }

    /**
     * 聚合查询：一次性返回所有活动+成员数（按年级降序、seqNum降序）
     * 用于用户端成绩统计页面，避免 N+1 查询
     */
    public List<Map<String, Object>> listAllActivitiesWithStats() {
        // 1. 一次查询所有活动
        List<StudyActivity> allActs = studyActivityMapper.selectList(
                new LambdaQueryWrapper<StudyActivity>().orderByDesc(StudyActivity::getGrade, StudyActivity::getSeqNum)
        );
        if (allActs.isEmpty()) return Collections.emptyList();

        // 2. 批量查询每个活动最新周期的成员数
        Map<Long, Long> memberCountMap = studyMemberMapper.countCurrentMembers().stream()
                .collect(Collectors.toMap(StudyMemberMapper.ActivityCount::activityId,
                        StudyMemberMapper.ActivityCount::memberCount));

        // 3. 组装结果
        List<Map<String, Object>> result = new ArrayList<>();
        for (StudyActivity act : allActs) {
            Map<String, Object> item = new HashMap<>();
            item.put("id", act.getId());
            item.put("title", act.getTitle());
            item.put("grade", act.getGrade());
            item.put("seqNum", act.getSeqNum());
            item.put("currentWeek", act.getCurrentWeek());
            item.put("activeWeek", act.getActiveWeek());
            item.put("status", act.getStatus());
            item.put("memberCount", memberCountMap.getOrDefault(act.getId(), 0L));
            result.add(item);
        }
        return result;
    }

    @Transactional
    public void createActivity(StudyActivity activity) {
        Setting gradeSetting = settingMapper.selectOne(
                new LambdaQueryWrapper<Setting>().eq(Setting::getSettingKey, "current_grade")
        );
        String currentGrade = gradeSetting != null ? gradeSetting.getSettingValue() : "2025";
        activity.setGrade(currentGrade);

        // 取该年级最大序号 + 1，避免软删除后 count 回退导致序号重复
        StudyActivity lastAct = studyActivityMapper.selectOne(
                new LambdaQueryWrapper<StudyActivity>()
                        .eq(StudyActivity::getGrade, currentGrade)
                        .orderByDesc(StudyActivity::getSeqNum)
                        .last("LIMIT 1")
        );
        int nextSeq = (lastAct != null && lastAct.getSeqNum() != null) ? lastAct.getSeqNum() + 1 : 1;
        activity.setSeqNum(nextSeq);
        activity.setCurrentWeek(1);
        activity.setActiveWeek(1);
        activity.setStatus(1);

        // 归档同年级所有进行中的活动
        studyActivityMapper.update(null, new LambdaUpdateWrapper<StudyActivity>()
                .eq(StudyActivity::getGrade, currentGrade)
                .eq(StudyActivity::getStatus, 1)
                .set(StudyActivity::getStatus, 0));

        studyActivityMapper.insert(activity);

        // 自动从换届表添加当前年级管理层为负责人
        autoAddLeadersFromTerm(activity);
    }

    /**
     * 从换届表中获取当前年级的管理层（排除普通成员），自动添加为负责人。
     * 通过 Position 表的 roleCode 区分：roleCode <= 2 为管理层（会长/管理员）
     */
    private void autoAddLeadersFromTerm(StudyActivity activity) {
        // 1. 从缓存获取管理层身份
        List<Position> adminPositions = cacheService.getAdminPositions();
        if (adminPositions.isEmpty()) return;
        List<Integer> adminPosIds = adminPositions.stream()
                .map(Position::getId).collect(Collectors.toList());

        // 2. 从换届表中筛选当前年级 + 管理层身份的人
        List<Term> terms = termMapper.selectList(
                new LambdaQueryWrapper<Term>()
                        .eq(Term::getGrade, activity.getGrade())
                        .in(Term::getPositionId, adminPosIds)
        );

        // 3. 去重后添加为负责人（从缓存获取用户信息）
        Set<Long> addedUsers = new HashSet<>();
        List<StudyLeader> newLeaders = new ArrayList<>();
        for (Term term : terms) {
            if (addedUsers.contains(term.getUserId())) continue;
            User user = cacheService.getUserById(term.getUserId());
            if (user != null) {
                StudyLeader leader = new StudyLeader();
                leader.setActivityId(activity.getId());
                leader.setUserId(user.getId());
                leader.setStudentId(user.getStudentId());
                newLeaders.add(leader);
                addedUsers.add(term.getUserId());
            }
        }
        if (!newLeaders.isEmpty()) studyLeaderMapper.insertLeaders(newLeaders);
    }

    /**
     * 获取活动详情 + 所有周期汇总数据
     */
    public Map<String, Object> getActivityDetail(Long activityId) {
        StudyActivity activity = studyActivityMapper.selectById(activityId);
        if (activity == null) throw new BusinessException("活动不存在");

        Map<String, Object> detail = new HashMap<>();
        detail.put("activity", activity);

        // 负责人列表
        detail.put("leaders", listLeaders(activityId, activity.getCurrentWeek()));

        Map<Integer, Long> memberCounts = studyMemberMapper.countByWeek(activityId).stream()
                .collect(Collectors.toMap(StudyMemberMapper.WeekCount::week, StudyMemberMapper.WeekCount::memberCount));
        detail.put("totalMembers", memberCounts.getOrDefault(activity.getCurrentWeek(), 0L));
        Map<Integer, StudyScoreMapper.WeekStats> scoreStats = studyScoreMapper.statsByWeek(activityId).stream()
                .collect(Collectors.toMap(StudyScoreMapper.WeekStats::week, row -> row));
        List<StudyMaterial> homeworkRows = studyMaterialMapper.selectList(
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getActivityId, activityId)
                        .eq(StudyMaterial::getFileType, 1)
                        .orderByAsc(StudyMaterial::getId));
        Map<Integer, StudyMaterial> homeworks = new HashMap<>();
        int maxWeek = activity.getCurrentWeek();
        for (StudyMaterial homework : homeworkRows) {
            homeworks.put(homework.getWeek(), homework);
            maxWeek = Math.max(maxWeek, homework.getWeek());
        }

        LocalDateTime detailNow = LocalDateTime.now(clock);
        List<Map<String, Object>> weekSummaries = new ArrayList<>();
        for (int w = 1; w <= maxWeek; w++) {
            Map<String, Object> ws = new HashMap<>();
            ws.put("week", w);
            ws.put("memberCount", memberCounts.getOrDefault(w, 0L));
            StudyScoreMapper.WeekStats stats = scoreStats.get(w);
            ws.put("scoredCount", stats == null ? 0 : stats.scoredCount());
            ws.put("avgScore", stats == null ? 0.0 : Math.round(stats.averageScore() * 10) / 10.0);

            StudyMaterial homework = homeworks.get(w);
            ws.put("homeworkTitle", homework != null ? homework.getTitle() : null);
            ws.put("homeworkFileUrl", homework != null ? homework.getFileUrl() : null);
            ws.put("homeworkFileName", homework != null ? homework.getFileName() : null);
            ws.put("homeworkPublishTime", homework != null ? homework.getPublishTime() : null);
            ws.put("homeworkPublished", homework == null ? null
                    : (homework.getPublishTime() == null || !homework.getPublishTime().isAfter(detailNow)));
            ws.put("scheduled", w > activity.getCurrentWeek());

            weekSummaries.add(ws);
        }
        detail.put("weekSummaries", weekSummaries);

        return detail;
    }

    /**
     * 获取单个周期完整数据
     */
    public List<Map<String, Object>> getCycleDetail(Long activityId, Integer week) {
        List<StudyMember> members = studyMemberMapper.selectList(
                new LambdaQueryWrapper<StudyMember>()
                        .eq(StudyMember::getActivityId, activityId)
                        .eq(StudyMember::getWeek, week)
        );
        if (members.isEmpty()) return List.of();

        // 负责人查询(仍需数据库，但无N+1)
        List<Long> leaderIds = members.stream().map(StudyMember::getLeaderId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, StudyLeader> leaderMap = new HashMap<>();
        if (!leaderIds.isEmpty()) {
            List<StudyLeader> leaders = studyLeaderMapper.selectBatchIds(leaderIds);
            leaderMap = leaders.stream().collect(Collectors.toMap(StudyLeader::getId, l -> l));
        }

        // 批量预加载：评分
        List<StudyScore> allScores = studyScoreMapper.selectList(
                new LambdaQueryWrapper<StudyScore>()
                        .eq(StudyScore::getActivityId, activityId)
                        .eq(StudyScore::getWeek, week)
        );
        Map<Long, StudyScore> scoreMap = allScores.stream()
                .collect(Collectors.toMap(StudyScore::getMemberUserId, s -> s, (a, b) -> a));

        // 批量预加载：作业提交
        List<StudyMaterial> allMaterials = studyMaterialMapper.selectList(
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getActivityId, activityId)
                        .eq(StudyMaterial::getWeek, week)
                        .eq(StudyMaterial::getFileType, 2)
        );
        Map<Long, List<StudyMaterial>> materialMap = allMaterials.stream()
                .collect(Collectors.groupingBy(StudyMaterial::getUserId));

        // 组装结果（用户信息从缓存获取，无额外查询）
        Map<Long, StudyLeader> finalLeaderMap = leaderMap;
        return members.stream().map(m -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", m.getId());
            map.put("userId", m.getUserId());
            map.put("leaderId", m.getLeaderId());
            map.put("week", m.getWeek());

            map.put("userName", cacheService.getUserName(m.getUserId()));
            map.put("studentId", cacheService.getStudentId(m.getUserId()));

            if (m.getLeaderId() != null) {
                StudyLeader leader = finalLeaderMap.get(m.getLeaderId());
                if (leader != null) {
                    map.put("leaderName", cacheService.getUserName(leader.getUserId()));
                }
            }
            if (!map.containsKey("leaderName")) map.put("leaderName", "未分配");

            StudyScore score = scoreMap.get(m.getUserId());
            map.put("score", score != null ? score.getScore() : null);
            map.put("comment", score != null ? score.getComment() : null);
            map.put("scoreId", score != null ? score.getId() : null);

            List<StudyMaterial> subs = materialMap.getOrDefault(m.getUserId(), List.of());
            map.put("submitted", !subs.isEmpty());
            map.put("materials", subs);

            return map;
        }).collect(Collectors.toList());
    }

    // ============= 负责人管理 =============

    public List<Map<String, Object>> listLeaders(Long activityId) {
        StudyActivity activity = studyActivityMapper.selectById(activityId);
        return listLeaders(activityId, activity == null ? 1 : activity.getCurrentWeek());
    }

    private List<Map<String, Object>> listLeaders(Long activityId, int currentWeek) {

        List<StudyLeader> leaders = studyLeaderMapper.selectList(
                new LambdaQueryWrapper<StudyLeader>().eq(StudyLeader::getActivityId, activityId)
        );
        if (leaders.isEmpty()) return List.of();

        // 只统计当前周期的成员数
        List<Long> leaderIds = leaders.stream().map(StudyLeader::getId).collect(Collectors.toList());
        List<StudyMember> allMembers = studyMemberMapper.selectList(
                new LambdaQueryWrapper<StudyMember>()
                        .eq(StudyMember::getActivityId, activityId)
                        .eq(StudyMember::getWeek, currentWeek)
                        .in(StudyMember::getLeaderId, leaderIds)
        );
        Map<Long, Long> memberCountMap = allMembers.stream()
                .collect(Collectors.groupingBy(StudyMember::getLeaderId, Collectors.counting()));

        return leaders.stream().map(l -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", l.getId());
            map.put("userId", l.getUserId());
            map.put("studentId", l.getStudentId());
            map.put("deleted", l.getDeleted());
            map.put("userName", cacheService.getUserName(l.getUserId()));
            map.put("memberCount", memberCountMap.getOrDefault(l.getId(), 0L));
            return map;
        }).collect(Collectors.toList());
    }

    @Transactional
    public void addLeader(StudyLeader leader) {
        User user = cacheService.getUserByStudentId(leader.getStudentId());
        if (user == null) throw new BusinessException("该学号用户不存在");
        StudyActivity activity = lockActivity(leader.getActivityId());
        checkLeaderAvailable(leader.getActivityId(), user.getId());
        leader.setUserId(user.getId());
        studyLeaderMapper.insert(leader);
        redistributeMembers(activity, null);
    }

    private void checkLeaderAvailable(Long activityId, Long userId) {
        StudyLeader existing = studyLeaderMapper.selectOne(new LambdaQueryWrapper<StudyLeader>()
                .eq(StudyLeader::getActivityId, activityId)
                .eq(StudyLeader::getUserId, userId)
                .last("LIMIT 1 FOR UPDATE"));
        if (existing != null) throw new BusinessException("该用户已是负责人");
    }

    @Transactional
    public void deleteLeader(Long id) {
        StudyLeader leader = studyLeaderMapper.selectById(id);
        if (leader == null) throw new BusinessException("负责人不存在");
        StudyActivity activity = studyActivityMapper.lock(leader.getActivityId());
        studyLeaderMapper.deleteById(id);
        if (activity != null) redistributeMembers(activity, id);
    }

    @Transactional
    public void restoreLeader(Long id) {
        // @TableLogic 的 updateById 会过滤掉已删除记录。
        StudyLeader leader = studyLeaderMapper.findDeleted(id);
        if (leader == null) throw new BusinessException("未找到已移除的负责人");
        StudyActivity activity = lockActivity(leader.getActivityId());
        checkLeaderAvailable(leader.getActivityId(), leader.getUserId());
        if (studyLeaderMapper.restore(id) == 1) redistributeMembers(activity, null);
    }

    private void redistributeMembers(StudyActivity activity, Long previousLeaderId) {
        List<StudyMember> members = currentMembers(activity);
        List<StudyMember> unassigned = members.stream()
                .filter(m -> Objects.equals(m.getLeaderId(), previousLeaderId)).toList();
        if (unassigned.isEmpty()) return;
        assignLeaders(activity.getId(), members, unassigned);
        forEachBatch(unassigned, studyMemberMapper::updateLeaders);
    }

    // ============= 成员管理 =============

    /**
     * 自动加入当前年级最新进行中的学习活动
     * @param userId 用户ID
     */
    @Transactional
    public void autoJoinLatest(Long userId) {
        Setting gradeSetting = settingMapper.selectOne(
                new LambdaQueryWrapper<Setting>().eq(Setting::getSettingKey, "current_grade")
        );
        String currentGrade = gradeSetting != null ? gradeSetting.getSettingValue() : "2025";

        StudyActivity latest = studyActivityMapper.selectOne(
                new LambdaQueryWrapper<StudyActivity>()
                        .eq(StudyActivity::getGrade, currentGrade)
                        .eq(StudyActivity::getStatus, 1)
                        .orderByDesc(StudyActivity::getSeqNum)
                        .last("LIMIT 1")
        );
        if (latest == null) throw new BusinessException("当前年级没有进行中的学习活动");
        memberJoin(latest.getId(), userId);
    }

    @Transactional
    public void memberJoin(Long activityId, Long userId) {
        if (batchMemberJoin(activityId, List.of(userId)) == 0) {
            throw new BusinessException("已加入该活动当前周期");
        }
    }

    @Transactional
    public int batchMemberJoin(Long activityId, List<Long> userIds) {
        if (userIds.isEmpty()) return 0;
        StudyActivity activity = lockActivity(activityId);
        List<StudyMember> members = currentMembers(activity);
        Set<Long> pending = new LinkedHashSet<>(userIds);
        members.forEach(m -> pending.remove(m.getUserId()));
        if (pending.isEmpty()) return 0;

        List<StudyMember> additions = new ArrayList<>();
        for (Long userId : pending) {
            additions.add(newMember(activityId, activity.getCurrentWeek(), userId));
        }
        assignLeaders(activityId, members, additions);
        insertMembers(additions);
        return additions.size();
    }

    private StudyActivity lockActivity(Long activityId) {
        StudyActivity activity = studyActivityMapper.lock(activityId);
        if (activity == null) throw new BusinessException("学习活动不存在");
        return activity;
    }

    private List<StudyMember> currentMembers(StudyActivity activity) {
        return studyMemberMapper.selectList(new LambdaQueryWrapper<StudyMember>()
                .select(StudyMember::getId, StudyMember::getUserId, StudyMember::getLeaderId)
                .eq(StudyMember::getActivityId, activity.getId())
                .eq(StudyMember::getWeek, activity.getCurrentWeek())
                .orderByAsc(StudyMember::getId).last("FOR UPDATE"));
    }

    private StudyMember newMember(Long activityId, int week, Long userId) {
        StudyMember member = new StudyMember();
        member.setActivityId(activityId);
        member.setWeek(week);
        member.setUserId(userId);
        return member;
    }

    private void insertMembers(List<StudyMember> members) {
        if (members.size() == 1) studyMemberMapper.insert(members.getFirst());
        else forEachBatch(members, studyMemberMapper::insertMembers);
    }

    private void forEachBatch(List<StudyMember> members, java.util.function.Consumer<List<StudyMember>> write) {
        int batchSize = 500;
        for (int from = 0; from < members.size(); from += batchSize) {
            write.accept(members.subList(from, Math.min(from + batchSize, members.size())));
        }
    }

    private record LeaderLoad(long id, int count) {}

    private void assignLeaders(Long activityId, List<StudyMember> members, List<StudyMember> unassigned) {
        List<StudyLeader> leaders = studyLeaderMapper.selectList(new LambdaQueryWrapper<StudyLeader>()
                .eq(StudyLeader::getActivityId, activityId).last("FOR UPDATE"));
        Map<Long, Integer> counts = new HashMap<>();
        for (StudyMember m : members) {
            if (m.getLeaderId() != null) counts.merge(m.getLeaderId(), 1, Integer::sum);
        }
        PriorityQueue<LeaderLoad> queue = new PriorityQueue<>(
                Comparator.comparingInt(LeaderLoad::count).thenComparingLong(LeaderLoad::id));
        for (StudyLeader leader : leaders) {
            queue.add(new LeaderLoad(leader.getId(), counts.getOrDefault(leader.getId(), 0)));
        }
        for (StudyMember member : unassigned) {
            LeaderLoad least = queue.poll();
            member.setLeaderId(least == null ? null : least.id());
            if (least != null) queue.add(new LeaderLoad(least.id(), least.count() + 1));
        }
    }

    public void reassignMember(Long memberId, Long leaderId) {
        StudyMember member = studyMemberMapper.selectById(memberId);
        if (member == null) throw new BusinessException("成员不存在");
        member.setLeaderId(leaderId);
        studyMemberMapper.updateById(member);
    }

    // ============= 周期管理 =============

    /**
     * 进入下一周期（随机均分成员）
     */
    @Transactional
    public void nextWeek(Long activityId) {
        StudyActivity activity = studyActivityMapper.lock(activityId);
        if (activity == null) throw new BusinessException("活动不存在");
        List<StudyLeader> leaders = studyLeaderMapper.selectList(new LambdaQueryWrapper<StudyLeader>()
                .eq(StudyLeader::getActivityId, activityId));
        advanceWeeks(activity, activity.getCurrentWeek() + 1, currentMembers(activity), leaders);
    }

    /** 每周独立打乱同一份名单，无负责人时保留成员并将 leader_id 留空。 */
    private void advanceWeeks(StudyActivity activity, int targetWeek, List<StudyMember> members, List<StudyLeader> leaders) {
        List<Long> users = members.stream().map(StudyMember::getUserId).distinct().collect(Collectors.toList());
        for (int week = activity.getCurrentWeek() + 1; week <= targetWeek; week++) {
            Collections.shuffle(users);
            List<StudyMember> additions = new ArrayList<>();
            for (int i = 0; i < users.size(); i++) {
                StudyMember member = newMember(activity.getId(), week, users.get(i));
                if (!leaders.isEmpty()) member.setLeaderId(leaders.get(i % leaders.size()).getId());
                additions.add(member);
            }
            insertMembers(additions);
        }
        activity.setCurrentWeek(targetWeek);
        activity.setActiveWeek(targetWeek);
        studyActivityMapper.updateById(activity);
    }

    /** 只处理下一周已到期的活动。连续到期可逐周补齐，遇到空档或未来排期即停。 */
    @Transactional
    public int processScheduledPublish() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<StudyActivity> activities = studyActivityMapper.lockDueActivities(now);
        if (activities.isEmpty()) return 0;
        List<Long> ids = activities.stream().map(StudyActivity::getId).toList();
        Map<Long, Set<Integer>> dueWeeks = studyMaterialMapper.selectList(new LambdaQueryWrapper<StudyMaterial>()
                        .select(StudyMaterial::getActivityId, StudyMaterial::getWeek)
                        .in(StudyMaterial::getActivityId, ids).eq(StudyMaterial::getFileType, 1)
                        .le(StudyMaterial::getPublishTime, now)).stream()
                .collect(Collectors.groupingBy(StudyMaterial::getActivityId,
                        Collectors.mapping(StudyMaterial::getWeek, Collectors.toSet())));
        Map<Long, List<StudyMember>> members = studyMemberMapper.currentRosters(ids).stream()
                .collect(Collectors.groupingBy(StudyMember::getActivityId));
        Map<Long, List<StudyLeader>> leaders = studyLeaderMapper.selectList(new LambdaQueryWrapper<StudyLeader>()
                        .in(StudyLeader::getActivityId, ids)).stream()
                .collect(Collectors.groupingBy(StudyLeader::getActivityId));
        int advanced = 0;
        for (StudyActivity activity : activities) {
            Long id = activity.getId();
            Set<Integer> weeks = dueWeeks.getOrDefault(id, Set.of());
            int target = activity.getCurrentWeek();
            while (weeks.contains(target + 1)) target++;
            if (target == activity.getCurrentWeek()) continue;
            advanced += target - activity.getCurrentWeek();
            advanceWeeks(activity, target, members.getOrDefault(id, List.of()), leaders.getOrDefault(id, List.of()));
            log.info("[StudySchedule] 活动 {} 自动进入第 {} 周（作业到达发布时间）", id, target);
        }
        return advanced;
    }

    /**
     * 作业排期列表（管理端）：返回该活动所有周的作业题目，含发布时间与是否已发布，
     * 供管理员查看/编辑当前及未来多周的排期。
     */
    public List<Map<String, Object>> getHomeworkSchedule(Long activityId) {
        List<StudyMaterial> homeworks = studyMaterialMapper.selectList(
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getActivityId, activityId)
                        .eq(StudyMaterial::getFileType, 1)
                        .orderByAsc(StudyMaterial::getWeek));
        LocalDateTime now = LocalDateTime.now(clock);
        Set<Long> ids = homeworks.stream().map(StudyMaterial::getOjSetId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = ids.isEmpty() ? Map.of() : studyOjService.names(ids);
        return homeworks.stream().map(h -> {
            Map<String, Object> m = new HashMap<>();
            m.put("week", h.getWeek());
            m.put("title", h.getTitle());
            m.put("fileUrl", h.getFileUrl());
            m.put("fileName", h.getFileName());
            m.put("publishTime", h.getPublishTime());
            if (h.getOjSetId() != null) {
                String name = names.get(h.getOjSetId());
                m.put("ojUnavailable", name == null);
                if (name != null) {
                    m.put("ojSetId", h.getOjSetId());
                    m.put("ojSetName", name);
                }
            }
            m.put("published", h.getPublishTime() == null || !h.getPublishTime().isAfter(now));
            return m;
        }).collect(Collectors.toList());
    }

    // ============= 作业管理 =============

    /**
     * 上传/替换作业题目（会长/管理员操作，一个周期一份）。
     * <p>支持给当前周或未来周提前排期：仅写入作业题目行，<b>不</b>推进周期、<b>不</b>创建成员，
     * 也就是不会凭空产生不存在周数的成员分配；真正进入该周由 {@link #processScheduledPublish()}
     * 在 publishTime 到达时自动完成。</p>
     *
     * @param publishTime 发布时间：null 表示立即发布；未来时间表示定时发布(发布前仅管理员可见)
     */
    @Transactional
    public void uploadHomework(Long activityId, Integer week, String title, String fileUrl,
                               String fileName, LocalDateTime publishTime) {
        uploadHomework(activityId, week, title, fileUrl, fileName, publishTime, null);
    }

    @Transactional
    public void uploadHomework(Long activityId, Integer week, String title, String fileUrl,
                               String fileName, LocalDateTime publishTime, Long ojSetId) {
        boolean attached = fileUrl != null && !fileUrl.isBlank();
        if (!attached && ojSetId == null) throw new BusinessException("请上传附件或选择练习题单");
        validateFileUrl(fileUrl);
        if (week == null || week < 1) throw new BusinessException("周期不合法");
        StudyActivity activity = studyActivityMapper.lock(activityId);
        if (activity == null) throw new BusinessException("活动不存在");
        // 未来周的“立即发布”由下一次调度处理，不能在保存时跳过中间周，也不能遗漏空时间。
        if (week > activity.getCurrentWeek() && publishTime == null) {
            publishTime = LocalDateTime.now(clock).withNano(0);
        }
        if (ojSetId != null) studyOjService.requireBindable(ojSetId);

        // 先删除该周已有的作业题目（upsert，便于随时修改）
        studyMaterialMapper.delete(
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getActivityId, activityId)
                        .eq(StudyMaterial::getWeek, week)
                        .eq(StudyMaterial::getFileType, 1)
        );
        // 旧正文缓存一起作废，避免换文件后还预览到旧内容
        homeworkPreviewService.evict(activityId, week);

        StudyMaterial material = new StudyMaterial();
        material.setActivityId(activityId);
        material.setWeek(week);
        material.setFileType(1);
        String fallback = attached ? fileName : "OJ 练习";
        material.setTitle(title == null || title.isBlank() ? fallback : title);
        // 兼容旧库中 file_url/file_name 的非空约束。
        material.setFileUrl(attached ? fileUrl : "");
        material.setFileName(attached && fileName != null ? fileName : "");
        material.setOjSetId(ojSetId);
        material.setPublishTime(publishTime);
        material.setUserId(Long.parseLong(cn.dev33.satoken.stp.StpUtil.getLoginId().toString()));
        studyMaterialMapper.insert(material);
    }

    /**
     * 删除指定周期的作业文件
     */
    @Transactional
    public void deleteHomework(Long activityId, Integer week) {
        if (studyActivityMapper.lock(activityId) == null) throw new BusinessException("活动不存在");
        studyMaterialMapper.delete(
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getActivityId, activityId)
                        .eq(StudyMaterial::getWeek, week)
                        .eq(StudyMaterial::getFileType, 1)
        );
        homeworkPreviewService.evict(activityId, week);
    }

    /** Database-only final step of an image migration. A failed cache eviction rolls back the URL update. */
    @Transactional
    public boolean replaceAdminHomeworkFileUrl(StudyMaterial material, String newUrl) {
        validateFileUrl(newUrl);
        int updated = studyMaterialMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getId, material.getId())
                        .eq(StudyMaterial::getFileType, 1)
                        .eq(StudyMaterial::getFileUrl, material.getFileUrl())
                        .set(StudyMaterial::getFileUrl, newUrl));
        if (updated != 1) return false;
        homeworkPreviewService.evict(material.getActivityId(), material.getWeek());
        return true;
    }

    /**
     * 学生删除自己提交的作业
     */
    @Transactional
    public void deleteMySubmission(Long activityId, Integer week, Long userId) {
        checkSubmission(activityId, week, userId, false);
        studyMaterialMapper.delete(submissionQuery(activityId, week, userId));
    }

    @Transactional
    public void submitStudentHomework(Long activityId, Integer week, Long userId, String title, String fileUrl, String fileName) {
        saveSubmission(activityId, week, userId, title, fileUrl, fileName, false);
    }

    /** 历史周只允许补交一次，不能替换已提交或已评分的作业。 */
    @Transactional
    public void lateSubmitStudentHomework(Long activityId, Integer week, Long userId, String title, String fileUrl, String fileName) {
        saveSubmission(activityId, week, userId, title, fileUrl, fileName, true);
    }

    private LambdaQueryWrapper<StudyMaterial> submissionQuery(Long activityId, Integer week, Long userId) {
        return new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getActivityId, activityId)
                .eq(StudyMaterial::getWeek, week)
                .eq(StudyMaterial::getFileType, 2)
                .eq(StudyMaterial::getUserId, userId);
    }

    private void saveSubmission(Long activityId, Integer week, Long userId, String title,
                                String fileUrl, String fileName, boolean late) {
        if (fileUrl == null || fileUrl.isBlank()) throw new BusinessException("请上传作业附件");
        validateFileUrl(fileUrl);
        checkSubmission(activityId, week, userId, late);
        if (late) {
            if (studyMaterialMapper.selectCount(submissionQuery(activityId, week, userId)) > 0) {
                throw new BusinessException("该周期作业已提交过，不能重复补交");
            }
        } else {
            studyMaterialMapper.delete(submissionQuery(activityId, week, userId));
        }
        StudyMaterial material = new StudyMaterial();
        material.setActivityId(activityId);
        material.setWeek(week);
        material.setFileType(2);
        material.setTitle(title != null ? title : fileName);
        material.setFileUrl(fileUrl);
        material.setFileName(fileName);
        material.setUserId(userId);
        studyMaterialMapper.insert(material);
        emailHooks.studySubmission(activityId, week, userId);
    }

    private void validateFileUrl(String value) {
        if (value == null || value.isBlank()) return;
        try {
            var uri = java.net.URI.create(value);
            if (value.length() > 4096 || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) { throw new BusinessException(400, "作业附件链接必须是有效的 HTTPS 地址"); }
    }

    private void checkSubmission(Long activityId, Integer week, Long userId, boolean late) {
        if (activityId == null) throw new BusinessException("学习活动不能为空");
        if (week == null || week < 1) throw new BusinessException("周期不合法");
        StudyActivity activity = lockActivity(activityId);
        if (!Integer.valueOf(1).equals(activity.getStatus())) {
            throw new BusinessException("学习活动已关闭，不能修改作业");
        }
        if (late) {
            if (week >= activity.getCurrentWeek()) throw new BusinessException("当前周期请使用正常提交，只能补交历史周期");
        } else if (!week.equals(activity.getActiveWeek())) {
            throw new BusinessException("仅可修改活动周期的作业");
        }

        if (studyMemberMapper.selectCount(new LambdaQueryWrapper<StudyMember>()
                .eq(StudyMember::getActivityId, activityId)
                .eq(StudyMember::getUserId, userId)
                .eq(StudyMember::getWeek, week)) == 0) {
            throw new BusinessException("该周期你尚未加入学习小组");
        }
        if (studyScoreMapper.selectCount(new LambdaQueryWrapper<StudyScore>()
                .eq(StudyScore::getActivityId, activityId)
                .eq(StudyScore::getWeek, week)
                .eq(StudyScore::getMemberUserId, userId)) > 0) {
            throw new BusinessException("该周期已评分，不能修改作业，如需调整请联系负责人");
        }
        StudyMaterial homework = studyMaterialMapper.selectOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getActivityId, activityId)
                .eq(StudyMaterial::getWeek, week)
                .eq(StudyMaterial::getFileType, 1));
        if (homework == null || (homework.getPublishTime() != null && homework.getPublishTime().isAfter(LocalDateTime.now(clock)))) {
            throw new BusinessException("该周期尚未发布作业");
        }
        if (homework.getOjSetId() != null && (homework.getFileUrl() == null || homework.getFileUrl().isBlank())) {
            throw new BusinessException("该周期请在 OJ 题单中作答");
        }
    }

    /**
     * 设置活动周期
     */
    @Transactional
    public void setActiveWeek(Long activityId, Integer week) {
        StudyActivity activity = studyActivityMapper.lock(activityId);
        if (activity == null) throw new BusinessException("活动不存在");
        if (week < 1 || week > activity.getCurrentWeek()) {
            throw new BusinessException("周期范围无效，当前最大周期为 " + activity.getCurrentWeek());
        }
        activity.setActiveWeek(week);
        studyActivityMapper.updateById(activity);
    }

    // ============= 评分 =============

    private LambdaQueryWrapper<StudyScore> checkScoring(StudyScore studyScore) {
        if (studyScore.getScore() == null || studyScore.getScore() < 1 || studyScore.getScore() > 10) {
            throw new BusinessException("分数范围为1-10");
        }
        if (studyScore.getComment() == null || studyScore.getComment().length() < 10) {
            throw new BusinessException("评语不得少于10个字");
        }

        // 和普通提交、补交、删除共用同一把活动行锁，防止评分检查与替换文件交错。
        lockActivity(studyScore.getActivityId());
        // 权限校验：评分人必须是该活动的负责人，且只能给分配给自己的成员评分
        StudyLeader leader = studyLeaderMapper.selectOne(
                new LambdaQueryWrapper<StudyLeader>()
                        .eq(StudyLeader::getActivityId, studyScore.getActivityId())
                        .eq(StudyLeader::getUserId, studyScore.getLeaderUserId())
                        .last("LIMIT 1"));
        if (leader == null) {
            throw new BusinessException("无权评分：您不是该学习活动的负责人");
        }
        StudyMember member = studyMemberMapper.selectOne(
                new LambdaQueryWrapper<StudyMember>()
                        .eq(StudyMember::getActivityId, studyScore.getActivityId())
                        .eq(StudyMember::getUserId, studyScore.getMemberUserId())
                        .eq(StudyMember::getWeek, studyScore.getWeek())
                        .last("LIMIT 1"));
        if (member == null) {
            throw new BusinessException("该成员本周期不在学习名单中");
        }
        if (member.getLeaderId() != null && !member.getLeaderId().equals(leader.getId())) {
            throw new BusinessException("无权评分：该成员未分配给您");
        }

        LambdaQueryWrapper<StudyScore> check = new LambdaQueryWrapper<>();
        check.eq(StudyScore::getActivityId, studyScore.getActivityId())
                .eq(StudyScore::getWeek, studyScore.getWeek())
                .eq(StudyScore::getMemberUserId, studyScore.getMemberUserId());
        return check;
    }

    @Transactional
    public void score(StudyScore studyScore) {
        LambdaQueryWrapper<StudyScore> check = checkScoring(studyScore);
        if (studyScoreMapper.selectCount(check) > 0) {
            throw new BusinessException("该成员本周期已评分");
        }

        // 活动锁只能保证写入顺序，仍需核对负责人打开页面时看到的附件。
        StudyMaterial current = studyMaterialMapper.selectOne(submissionQuery(
                studyScore.getActivityId(), studyScore.getWeek(), studyScore.getMemberUserId())
                .select(StudyMaterial::getId));
        if (!Objects.equals(studyScore.getExpectedSubmissionId(), current == null ? null : current.getId())) {
            throw new BusinessException(409, "作业提交已变更，请刷新后重新核对");
        }

        try {
            studyScoreMapper.insert(studyScore);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发评分：唯一约束 uk_activity_week_member 兜底
            throw new BusinessException("该成员本周期已评分");
        }
    }

    @Transactional
    public void rescore(StudyScore studyScore) {
        LambdaQueryWrapper<StudyScore> check = checkScoring(studyScore);
        StudyScore oldStudyScore = studyScoreMapper.selectOne(check);
        if (oldStudyScore == null) {
            throw new BusinessException("该成员本周期尚未评分，无法修改");
        }

        // 把本次要修改的字段写到查出来的记录上，再按主键更新
        oldStudyScore.setScore(studyScore.getScore());
        oldStudyScore.setComment(studyScore.getComment());
        oldStudyScore.setLeaderUserId(studyScore.getLeaderUserId());
        int rows = studyScoreMapper.updateById(oldStudyScore);
        if (rows == 0) {
            throw new BusinessException("修改失败，请重试");
        }
    }


    public List<Map<String, Object>> scoreOverview(Long activityId, Integer week) {
        LambdaQueryWrapper<StudyScore> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StudyScore::getActivityId, activityId);
        if (week != null) wrapper.eq(StudyScore::getWeek, week);
        wrapper.orderByDesc(StudyScore::getScore);
        List<StudyScore> scores = studyScoreMapper.selectList(wrapper);

        return scores.stream().map(s -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", s.getId());
            map.put("week", s.getWeek());
            map.put("score", s.getScore());
            map.put("comment", s.getComment());
            map.put("createdAt", s.getCreatedAt());
            map.put("memberName", cacheService.getUserName(s.getMemberUserId()));
            map.put("memberStudentId", cacheService.getStudentId(s.getMemberUserId()));
            map.put("leaderName", cacheService.getUserName(s.getLeaderUserId()));
            return map;
        }).collect(Collectors.toList());
    }

    // ============= 统计 =============

    public long countStudyActivities() {
        return studyActivityMapper.selectCount(null);
    }

    public long countStudyActivitiesByGrade(String grade) {
        return studyActivityMapper.selectCount(
                new LambdaQueryWrapper<StudyActivity>().eq(StudyActivity::getGrade, grade)
        );
    }

    /**
     * 关闭活动
     */
    @Transactional
    public void closeActivity(Long activityId) {
        StudyActivity activity = studyActivityMapper.lock(activityId);
        if (activity == null) throw new BusinessException("活动不存在");
        activity.setStatus(0);
        studyActivityMapper.updateById(activity);
    }

    // ============= 用户端专用 =============

    /**
     * 查询用户在当前年级最新活动中的学习状态
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getMyStatus(Long userId) {
        Setting gradeSetting = settingMapper.selectOne(
                new LambdaQueryWrapper<Setting>().eq(Setting::getSettingKey, "current_grade")
        );
        String currentGrade = gradeSetting != null ? gradeSetting.getSettingValue() : "2025";

        // 查找当前年级最新的进行中活动
        StudyActivity latest = studyActivityMapper.selectOne(
                new LambdaQueryWrapper<StudyActivity>()
                        .eq(StudyActivity::getGrade, currentGrade)
                        .eq(StudyActivity::getStatus, 1)
                        .orderByDesc(StudyActivity::getSeqNum)
                        .last("LIMIT 1")
        );

        Map<String, Object> result = new HashMap<>();
        if (latest == null) {
            result.put("hasActivity", false);
            return result;
        }

        result.put("hasActivity", true);
        result.put("activity", latest);
        result.put("isLeader", studyLeaderMapper.selectCount(new LambdaQueryWrapper<StudyLeader>()
                .eq(StudyLeader::getActivityId, latest.getId()).eq(StudyLeader::getUserId, userId)) > 0);

        // 检查用户是否已加入该活动（不限周期，加入的是活动）
        Long memberCount = studyMemberMapper.selectCount(
                new LambdaQueryWrapper<StudyMember>()
                        .eq(StudyMember::getActivityId, latest.getId())
                        .eq(StudyMember::getUserId, userId)
        );
        result.put("joined", memberCount > 0);

        // 当前周期作业（学生端：仅返回已发布的作业，未到发布时间的对学生不可见）
        LocalDateTime now = LocalDateTime.now(clock);
        StudyMaterial homework = studyMaterialMapper.selectOne(
                new LambdaQueryWrapper<StudyMaterial>()
                        .eq(StudyMaterial::getActivityId, latest.getId())
                        .eq(StudyMaterial::getWeek, latest.getActiveWeek())
                        .eq(StudyMaterial::getFileType, 1)
                        .and(w -> w.isNull(StudyMaterial::getPublishTime)
                                .or().le(StudyMaterial::getPublishTime, now))
        );
        Map<String, Object> progress = null;
        if (homework != null && homework.getOjSetId() != null) {
            progress = studyOjService.mine(homework, userId);
            if (progress == null) homework = null;
        }
        result.put("ojProgress", progress);
        result.put("homework", homework);
        result.put("lateSubmissionWeeks", memberCount == 0 ? List.of()
                : studyMaterialMapper.lateSubmissionWeeks(latest.getId(), userId, latest.getCurrentWeek(), now));

        // 用户本周期提交情况
        if (memberCount > 0) {
            List<StudyMaterial> submissions = studyMaterialMapper.selectList(
                    new LambdaQueryWrapper<StudyMaterial>()
                            .eq(StudyMaterial::getActivityId, latest.getId())
                            .eq(StudyMaterial::getWeek, latest.getActiveWeek())
                            .eq(StudyMaterial::getFileType, 2)
                            .eq(StudyMaterial::getUserId, userId)
            );
            result.put("submitted", !submissions.isEmpty());
            result.put("submissions", submissions);

            // 当前周期的评分
            StudyScore weekScore = studyScoreMapper.selectOne(
                    new LambdaQueryWrapper<StudyScore>()
                            .eq(StudyScore::getActivityId, latest.getId())
                            .eq(StudyScore::getWeek, latest.getActiveWeek())
                            .eq(StudyScore::getMemberUserId, userId)
            );
            if (weekScore != null) {
                Map<String, Object> scoreInfo = new HashMap<>();
                scoreInfo.put("score", weekScore.getScore());
                scoreInfo.put("comment", weekScore.getComment());
                scoreInfo.put("leaderName", cacheService.getUserName(weekScore.getLeaderUserId()));
                scoreInfo.put("createdAt", weekScore.getCreatedAt());
                result.put("weekScore", scoreInfo);
            }
        }

        return result;
    }

    /**
     * 查询用户在所有活动中的成绩
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getMyScores(Long userId) {
        // 获取当前年级
        Setting gradeSetting = settingMapper.selectOne(
                new LambdaQueryWrapper<Setting>().eq(Setting::getSettingKey, "current_grade")
        );
        String currentGrade = gradeSetting != null ? gradeSetting.getSettingValue() : "2025";

        // 只查询当前年级中进行中的活动
        List<StudyActivity> gradeActivities = studyActivityMapper.selectList(
                new LambdaQueryWrapper<StudyActivity>()
                        .eq(StudyActivity::getGrade, currentGrade)
                        .eq(StudyActivity::getStatus, 1)
                        .orderByDesc(StudyActivity::getSeqNum)
        );

        Map<String, Object> result = new HashMap<>();
        if (gradeActivities.isEmpty()) {
            result.put("activities", List.of());
            return result;
        }

        Set<Long> gradeActivityIds = gradeActivities.stream()
                .map(StudyActivity::getId).collect(Collectors.toSet());

        // 获取用户在当前年级活动中的成员记录
        List<StudyMember> memberships = studyMemberMapper.selectList(
                new LambdaQueryWrapper<StudyMember>()
                        .eq(StudyMember::getUserId, userId)
                        .in(StudyMember::getActivityId, gradeActivityIds)
        );

        Set<Long> joinedActivityIds = memberships.stream()
                .map(StudyMember::getActivityId).collect(Collectors.toSet());

        if (joinedActivityIds.isEmpty()) {
            result.put("activities", List.of());
            return result;
        }

        // 只保留用户参与过的当前年级活动
        List<StudyActivity> activities = gradeActivities.stream()
                .filter(a -> joinedActivityIds.contains(a.getId()))
                .collect(Collectors.toList());

        // 获取用户在这些活动中的所有成绩
        List<StudyScore> allScores = studyScoreMapper.selectList(
                new LambdaQueryWrapper<StudyScore>()
                        .eq(StudyScore::getMemberUserId, userId)
                        .in(StudyScore::getActivityId, joinedActivityIds)
        );
        Map<Long, List<StudyScore>> scoresByActivity = allScores.stream()
                .collect(Collectors.groupingBy(StudyScore::getActivityId));

        Map<Long, StudyScoreMapper.PersonalRank> ranks = studyScoreMapper.personalRanks(joinedActivityIds, userId)
                .stream().collect(Collectors.toMap(StudyScoreMapper.PersonalRank::activityId, row -> row));

        List<Map<String, Object>> activityList = activities.stream().map(a -> {
            Map<String, Object> am = new HashMap<>();
            am.put("activityId", a.getId());
            am.put("title", a.getTitle());
            am.put("grade", a.getGrade());
            am.put("seqNum", a.getSeqNum());
            am.put("status", a.getStatus());

            List<StudyScore> scores = scoresByActivity.getOrDefault(a.getId(), List.of());
            List<Map<String, Object>> scoreList = scores.stream().map(s -> {
                Map<String, Object> sm = new HashMap<>();
                sm.put("week", s.getWeek());
                sm.put("score", s.getScore());
                sm.put("comment", s.getComment());
                sm.put("createdAt", s.getCreatedAt());
                sm.put("leaderName", cacheService.getUserName(s.getLeaderUserId()));
                return sm;
            }).collect(Collectors.toList());
            am.put("scores", scoreList);

            int totalScore = scores.stream().mapToInt(StudyScore::getScore).sum();
            am.put("totalScore", totalScore);

            StudyScoreMapper.PersonalRank rank = ranks.get(a.getId());
            am.put("rank", rank == null ? 1L : rank.placing());
            am.put("totalParticipants", rank == null ? 0 : rank.participants());

            return am;
        }).collect(Collectors.toList());

        result.put("activities", activityList);
        return result;
    }

    /**
     * 成绩排名（分页，按总分倒序）
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getRanking(Long activityId, int current, int size) {
        if (current < 1 || size < 1 || size > 100) throw new BusinessException("页码须为正数，每页条数为 1 至 100");
        long offset = (current - 1L) * size;
        List<StudyScoreMapper.Standing> page = studyScoreMapper.rankingPage(activityId, offset, size);
        int total = page.isEmpty() ? (offset == 0 ? 0 : studyScoreMapper.countParticipants(activityId))
                : page.getFirst().participants();
        List<Map<String, Object>> records = new ArrayList<>();
        for (StudyScoreMapper.Standing entry : page) {
            Map<String, Object> map = new HashMap<>();
            map.put("rank", entry.placing());
            map.put("userId", entry.userId());
            map.put("totalScore", entry.totalScore());
            map.put("userName", cacheService.getUserName(entry.userId()));
            map.put("studentId", cacheService.getStudentId(entry.userId()));
            records.add(map);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("records", records);
        result.put("total", total);
        return result;
    }
}
