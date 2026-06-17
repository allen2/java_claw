package com.claw.core.session;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

/**
 * SessionStore 单元测试：验证 JSONL 会话持久化和 resume 逻辑
 */
class SessionStoreTest {

    @Test
    void savesAndLoadsSession(@TempDir Path tempDir) {
        SessionStore store = new SessionStore(tempDir.toString());
        ConversationSession session = new ConversationSession("test-session-1", "claude-opus-4-7");
        session.addUserMessage("Hello");
        session.addAssistantMessage("Hi there!", 10, 5);

        store.save(session);

        Optional<ConversationSession> loaded = store.load("test-session-1");
        assertTrue(loaded.isPresent());
        assertEquals("test-session-1", loaded.get().getSessionId());
        assertEquals("claude-opus-4-7", loaded.get().getModel());
        assertEquals(2, loaded.get().getMessages().size());
    }

    @Test
    void returnsEmptyWhenSessionNotFound(@TempDir Path tempDir) {
        SessionStore store = new SessionStore(tempDir.toString());
        Optional<ConversationSession> result = store.load("non-existent-session");
        assertFalse(result.isPresent());
    }

    @Test
    void appendsMessagesToExistingSession(@TempDir Path tempDir) {
        SessionStore store = new SessionStore(tempDir.toString());
        ConversationSession session = new ConversationSession("session-append", "claude-opus-4-7");
        session.addUserMessage("First");
        store.save(session);

        // 追加新消息
        session.addAssistantMessage("Response", 5, 3);
        store.save(session);

        Optional<ConversationSession> loaded = store.load("session-append");
        assertTrue(loaded.isPresent());
        assertEquals(2, loaded.get().getMessages().size());
    }

    @Test
    void accumulatesTokenUsage(@TempDir Path tempDir) {
        SessionStore store = new SessionStore(tempDir.toString());
        ConversationSession session = new ConversationSession("session-tokens", "claude-opus-4-7");
        session.addUserMessage("Hello");
        session.addAssistantMessage("Hi", 100, 50);
        session.addUserMessage("How are you?");
        session.addAssistantMessage("Fine", 200, 80);

        store.save(session);

        Optional<ConversationSession> loaded = store.load("session-tokens");
        assertTrue(loaded.isPresent());
        assertEquals(300, loaded.get().getTotalInputTokens());
        assertEquals(130, loaded.get().getTotalOutputTokens());
    }
}
