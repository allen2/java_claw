package com.claw.core.ft;

import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionDO;
import com.claw.core.session.SessionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FT: 会话持久化全链路测试
 * 验证 SessionStore 的存取、resume、多会话隔离
 */
class SessionPersistFT {

    @TempDir
    Path tempDir;

    /**
     * FT-SESSION-01: 保存后能按 sessionId 恢复，消息条数和内容完整
     */
    @Test
    void saveAndReloadPreservesAllMessages() {
        SessionStore store = new SessionStore(tempDir.toString());

        ConversationSession session = new ConversationSession("sess-001", "claude-opus-4-7");
        session.addUserMessage("你好");
        session.addAssistantMessage("我是助手", 10, 20);
        session.addUserMessage("谢谢");

        store.save(session);

        Optional<ConversationSession> loaded = store.load("sess-001");
        assertTrue(loaded.isPresent(), "应能加载已保存的会话");

        ConversationSession reloaded = loaded.get();
        assertEquals(3, reloaded.getMessages().size(), "消息条数应为 3");

        SessionDO first = reloaded.getMessages().get(0);
        assertEquals("user_message", first.getType());
        assertEquals("你好", first.getContent());

        SessionDO second = reloaded.getMessages().get(1);
        assertEquals("assistant_message", second.getType());
        assertEquals("我是助手", second.getContent());
        assertEquals(10, second.getInputTokens());
        assertEquals(20, second.getOutputTokens());
    }

    /**
     * FT-SESSION-02: 加载不存在的 sessionId 返回 empty
     */
    @Test
    void loadNonExistentSessionReturnsEmpty() {
        SessionStore store = new SessionStore(tempDir.toString());
        Optional<ConversationSession> result = store.load("no-such-session");
        assertFalse(result.isPresent());
    }

    /**
     * FT-SESSION-03: 多个会话互相隔离，JSONL 文件分开存储
     */
    @Test
    void multipleSessionsAreIsolated() {
        SessionStore store = new SessionStore(tempDir.toString());

        ConversationSession a = new ConversationSession("sess-A", "claude-opus-4-7");
        a.addUserMessage("会话A消息");

        ConversationSession b = new ConversationSession("sess-B", "claude-opus-4-7");
        b.addUserMessage("会话B消息1");
        b.addUserMessage("会话B消息2");

        store.save(a);
        store.save(b);

        ConversationSession reloadedA = store.load("sess-A")
                .orElseThrow(() -> new RuntimeException("sess-A 未找到"));
        ConversationSession reloadedB = store.load("sess-B")
                .orElseThrow(() -> new RuntimeException("sess-B 未找到"));

        assertEquals(1, reloadedA.getMessages().size());
        assertEquals(2, reloadedB.getMessages().size());
        assertEquals("会话A消息", reloadedA.getMessages().get(0).getContent());
        assertEquals("会话B消息2", reloadedB.getMessages().get(1).getContent());
    }

    /**
     * FT-SESSION-04: 覆盖保存（同 sessionId 保存两次）应以最新内容为准
     */
    @Test
    void overwriteSaveUsesLatestContent() {
        SessionStore store = new SessionStore(tempDir.toString());

        ConversationSession session = new ConversationSession("sess-ow", "claude-opus-4-7");
        session.addUserMessage("第一条消息");
        store.save(session);

        // 加载后追加并再次保存
        ConversationSession loaded = store.load("sess-ow")
                .orElseThrow(() -> new RuntimeException("sess-ow 未找到"));
        loaded.addAssistantMessage("回复消息", 5, 10);
        store.save(loaded);

        ConversationSession final_ = store.load("sess-ow")
                .orElseThrow(() -> new RuntimeException("最终 sess-ow 未找到"));
        assertEquals(2, final_.getMessages().size());
        assertEquals("回复消息", final_.getMessages().get(1).getContent());
    }
}
