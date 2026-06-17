package com.claw.core.session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SessionCompactor 单元测试
 */
class SessionCompactorTest {

    private SessionCompactor compactor;
    private CompactionConfig config;

    @BeforeEach
    void setUp() {
        // 低阈值方便测试：超过 50 token 就压缩，保留最近 2 条
        config = new CompactionConfig(2, 50L);
        compactor = new SessionCompactor(config);
    }

    // -----------------------------------------------------------------------
    // shouldCompact 测试
    // -----------------------------------------------------------------------

    @Test
    void shouldNotCompact_whenFewMessages() {
        ConversationSession session = buildSession("s1", "model");
        addUser(session, "hello");
        addAssistant(session, "hi there");

        // 消息数 2 <= preserve 2，不压缩
        assertFalse(compactor.shouldCompact(session));
    }

    @Test
    void shouldNotCompact_whenTokensBelowThreshold() {
        // 保留 2，但 token 低于阈值
        CompactionConfig highThreshold = new CompactionConfig(2, 100_000L);
        SessionCompactor c = new SessionCompactor(highThreshold);

        ConversationSession session = buildSession("s1", "model");
        addUser(session, "hi");
        addAssistant(session, "hello");
        addUser(session, "how are you?");
        addAssistant(session, "I am fine.");

        assertFalse(c.shouldCompact(session));
    }

    @Test
    void shouldCompact_whenTokensExceedThreshold() {
        // 超过 50 token 阈值
        ConversationSession session = buildSession("s1", "model");
        // 每条约 50 chars → 50/4+1 = 13 token；3 条 × 2 配对 = 78 token
        String longText = new String(new char[50]).replace('\0', 'a');
        addUser(session, longText);
        addAssistant(session, longText);
        addUser(session, longText);
        addAssistant(session, longText);
        addUser(session, longText);
        addAssistant(session, longText);

        assertTrue(compactor.shouldCompact(session));
    }

    // -----------------------------------------------------------------------
    // estimateTokens 测试
    // -----------------------------------------------------------------------

    @Test
    void estimateTokens_emptyList() {
        assertEquals(0L, compactor.estimateTokens(new ArrayList<>()));
    }

    @Test
    void estimateTokens_singleMessage() {
        List<SessionDO> msgs = new ArrayList<>();
        SessionDO msg = new SessionDO();
        msg.setContent("abcd"); // 4 chars → 4/4+1 = 2
        msgs.add(msg);

        assertEquals(2L, compactor.estimateTokens(msgs));
    }

    @Test
    void estimateTokens_nullContent() {
        List<SessionDO> msgs = new ArrayList<>();
        SessionDO msg = new SessionDO();
        msg.setContent(null);
        msgs.add(msg);

        // null content → 1 token
        assertEquals(1L, compactor.estimateTokens(msgs));
    }

    // -----------------------------------------------------------------------
    // compact 测试
    // -----------------------------------------------------------------------

    @Test
    void compact_smallSession_removesOldMessages() {
        // 4 条消息，保留 2，压缩前 2
        ConversationSession session = buildSession("sid", "claude-opus");
        addUser(session, "first question");
        addAssistant(session, "first answer");
        addUser(session, "second question");
        addAssistant(session, "second answer");

        CompactionResult result = compactor.compact(session);

        assertNotNull(result);
        assertEquals(2, result.getRemovedMessageCount());

        // 压缩后：1 系统消息 + 2 保留消息 = 3
        ConversationSession compacted = result.getCompactedSession();
        assertEquals(3, compacted.getMessages().size());
        assertEquals("system", compacted.getMessages().get(0).getType());
    }

    @Test
    void compact_systemMessageContainsPreamble() {
        ConversationSession session = buildSession("sid", "model");
        addUser(session, "question one");
        addAssistant(session, "answer one");
        addUser(session, "question two");
        addAssistant(session, "answer two");

        CompactionResult result = compactor.compact(session);

        String systemContent = result.getCompactedSession().getMessages().get(0).getContent();
        assertTrue(systemContent.contains(SessionCompactor.COMPACT_CONTINUATION_PREAMBLE),
                "系统消息应包含压缩前言");
        assertTrue(systemContent.contains(SessionCompactor.COMPACT_DIRECT_RESUME_INSTRUCTION),
                "系统消息应包含恢复指令");
    }

    @Test
    void compact_preservesRecentMessages() {
        ConversationSession session = buildSession("sid", "model");
        addUser(session, "old message 1");
        addAssistant(session, "old answer 1");
        addUser(session, "recent message A");
        addAssistant(session, "recent answer B");

        CompactionResult result = compactor.compact(session);
        ConversationSession compacted = result.getCompactedSession();

        // 最后 2 条应与原始保留消息内容一致
        List<SessionDO> msgs = compacted.getMessages();
        assertEquals("recent message A", msgs.get(msgs.size() - 2).getContent());
        assertEquals("recent answer B", msgs.get(msgs.size() - 1).getContent());
    }

    @Test
    void compact_formattedSummaryContainsSummaryHeader() {
        ConversationSession session = buildSession("sid", "model");
        addUser(session, "user text");
        addAssistant(session, "assistant text");
        addUser(session, "more");
        addAssistant(session, "ok");

        CompactionResult result = compactor.compact(session);
        assertTrue(result.getFormattedSummary().startsWith("Summary:"),
                "格式化摘要应以 'Summary:' 开头");
    }

    // -----------------------------------------------------------------------
    // findSafeCutIndex 测试（工具配对边界保护）
    // -----------------------------------------------------------------------

    @Test
    void findSafeCutIndex_noToolPairs_returnsTarget() {
        List<SessionDO> messages = new ArrayList<>();
        addUserMsg(messages, "user question");
        addAssistantMsg(messages, "assistant answer");
        addUserMsg(messages, "follow up");
        addAssistantMsg(messages, "follow answer");

        // targetIndex=2 → user message "follow up"，不含 tool_result，安全
        int safe = compactor.findSafeCutIndex(messages, 2);
        assertEquals(2, safe);
    }

    @Test
    void findSafeCutIndex_toolResultAtCut_movesBack() {
        List<SessionDO> messages = new ArrayList<>();
        addUserMsg(messages, "user question");

        // assistant 消息包含 tool_use
        String toolUseContent = "[{\"type\":\"tool_use\",\"name\":\"bash\",\"id\":\"tu1\"}]";
        addAssistantMsg(messages, toolUseContent);

        // user 消息包含 tool_result（配对）
        String toolResultContent = "[{\"type\":\"tool_result\",\"tool_use_id\":\"tu1\",\"content\":\"ok\"}]";
        addUserMsg(messages, toolResultContent);

        addAssistantMsg(messages, "final answer");

        // targetIndex=2 → tool_result 消息，前一条是 tool_use → 不安全，应退至 1
        int safe = compactor.findSafeCutIndex(messages, 2);
        assertEquals(1, safe);
    }

    @Test
    void findSafeCutIndex_zeroIndex_returnsZero() {
        List<SessionDO> messages = new ArrayList<>();
        addUserMsg(messages, "msg");

        assertEquals(0, compactor.findSafeCutIndex(messages, 0));
    }

    // -----------------------------------------------------------------------
    // formatSummary 测试
    // -----------------------------------------------------------------------

    @Test
    void formatSummary_stripsSummaryTags() {
        String raw = "<summary>\nsome content here\n</summary>";
        String formatted = compactor.formatSummary(raw);

        assertFalse(formatted.contains("<summary>"));
        assertFalse(formatted.contains("</summary>"));
        assertTrue(formatted.startsWith("Summary:"));
        assertTrue(formatted.contains("some content here"));
    }

    @Test
    void formatSummary_stripsAnalysisBlock() {
        String raw = "<analysis>thinking...</analysis>\n<summary>\ncontent\n</summary>";
        String formatted = compactor.formatSummary(raw);

        assertFalse(formatted.contains("<analysis>"));
        assertFalse(formatted.contains("thinking..."));
        assertTrue(formatted.contains("content"));
    }

    @Test
    void formatSummary_collapsesBlankLines() {
        String raw = "<summary>\nline1\n\n\n\nline2\n</summary>";
        String formatted = compactor.formatSummary(raw);

        assertFalse(formatted.contains("\n\n\n"), "不应有连续 3 个以上空行");
    }

    // -----------------------------------------------------------------------
    // mergeCompactSummaries 测试
    // -----------------------------------------------------------------------

    @Test
    void mergeCompactSummaries_combinesBothSummaries() {
        String existingSystem = SessionCompactor.COMPACT_CONTINUATION_PREAMBLE
                + "\n\nSummary:\nold context\n\n"
                + SessionCompactor.COMPACT_DIRECT_RESUME_INSTRUCTION;
        String newSummary = "<summary>\nnew context\n</summary>";

        String merged = compactor.mergeCompactSummaries(existingSystem, newSummary);

        assertTrue(merged.contains("Previously compacted context highlights:"),
                "合并摘要应包含旧摘要标题");
        assertTrue(merged.contains("Newly compacted context:"),
                "合并摘要应包含新摘要标题");
        assertTrue(merged.contains("new context"));
    }

    // -----------------------------------------------------------------------
    // 重复压缩测试
    // -----------------------------------------------------------------------

    @Test
    void compact_recompaction_mergesSummaries() {
        // 第一次压缩
        ConversationSession session = buildSession("sid", "model");
        addUser(session, "first");
        addAssistant(session, "reply1");
        addUser(session, "second");
        addAssistant(session, "reply2");

        CompactionResult first = compactor.compact(session);
        ConversationSession firstCompacted = first.getCompactedSession();

        // 向压缩后的会话追加新消息，再次触发压缩
        String pad = new String(new char[50]).replace('\0', 'x');
        addUser(firstCompacted, "third question " + pad);
        addAssistant(firstCompacted, "third answer " + pad);
        addUser(firstCompacted, "fourth question " + pad);
        addAssistant(firstCompacted, "fourth answer " + pad);

        CompactionResult second = compactor.compact(firstCompacted);
        String systemContent = second.getCompactedSession().getMessages().get(0).getContent();

        // 二次压缩系统消息应包含合并摘要特征
        assertTrue(systemContent.contains(SessionCompactor.COMPACT_CONTINUATION_PREAMBLE));
    }

    // -----------------------------------------------------------------------
    // 辅助方法
    // -----------------------------------------------------------------------

    private ConversationSession buildSession(String sessionId, String model) {
        return new ConversationSession(sessionId, model);
    }

    private void addUser(ConversationSession session, String content) {
        session.addUserMessage(content);
    }

    private void addAssistant(ConversationSession session, String content) {
        session.addAssistantMessage(content, 0, 0);
    }

    private void addUserMsg(List<SessionDO> list, String content) {
        SessionDO msg = new SessionDO();
        msg.setType("user_message");
        msg.setContent(content);
        list.add(msg);
    }

    private void addAssistantMsg(List<SessionDO> list, String content) {
        SessionDO msg = new SessionDO();
        msg.setType("assistant_message");
        msg.setContent(content);
        list.add(msg);
    }
}
