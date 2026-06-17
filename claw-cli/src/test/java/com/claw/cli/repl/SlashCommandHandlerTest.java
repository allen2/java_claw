package com.claw.cli.repl;

import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionCompactor;
import com.claw.core.session.SessionStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * SlashCommandHandler 单元测试
 */
@ExtendWith(MockitoExtension.class)
class SlashCommandHandlerTest {

    @Mock
    private SessionCompactor sessionCompactor;

    @Mock
    private SessionStore sessionStore;

    private ClawConfig config;
    private SlashCommandHandler handler;
    private StringWriter stringWriter;
    private PrintWriter writer;

    @BeforeEach
    void setUp() {
        config = new ClawConfig();
        config.setModel("claude-opus-4-7");
        config.setPermissionMode(PermissionMode.READ_ONLY);
        config.setWorkspaceRoot("/workspace");
        config.setBaseUrl("https://api.anthropic.com");
        config.setMaxTokens(8096);

        handler = new SlashCommandHandler(sessionCompactor, sessionStore, config);
        stringWriter = new StringWriter();
        writer = new PrintWriter(stringWriter, true);
    }

    private ConversationSession newSession() {
        ConversationSession s = new ConversationSession("test-id", "claude-opus-4-7");
        s.addUserMessage("hello");
        return s;
    }

    // -----------------------------------------------------------------------
    // /help
    // -----------------------------------------------------------------------

    @Test
    void help_returnsHandled() {
        SlashCommandHandler.CommandResult result = handler.handle("/help", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.HANDLED, result.getAction());
    }

    @Test
    void help_outputContainsCommands() {
        handler.handle("/help", newSession(), writer);
        String out = stringWriter.toString();
        assertTrue(out.contains("/compact"));
        assertTrue(out.contains("/resume"));
        assertTrue(out.contains("/model"));
        assertTrue(out.contains("/permissions"));
        assertTrue(out.contains("/cost"));
        assertTrue(out.contains("/status"));
    }

    // -----------------------------------------------------------------------
    // /exit
    // -----------------------------------------------------------------------

    @Test
    void exit_returnsExit() {
        SlashCommandHandler.CommandResult result = handler.handle("/exit", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.EXIT, result.getAction());
    }

    @Test
    void quit_aliasWorksLikeExit() {
        SlashCommandHandler.CommandResult result = handler.handle("/quit", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.EXIT, result.getAction());
    }

    // -----------------------------------------------------------------------
    // /clear
    // -----------------------------------------------------------------------

    @Test
    void clear_returnsReplaceSession() {
        doNothing().when(sessionStore).save(any());
        ConversationSession session = newSession();
        SlashCommandHandler.CommandResult result = handler.handle("/clear", session, writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.REPLACE_SESSION, result.getAction());
        assertNotNull(result.getNewSession());
        assertNotEquals(session.getSessionId(), result.getNewSession().getSessionId());
        assertEquals(0, result.getNewSession().getMessages().size());
    }

    @Test
    void clear_savesOldSession() {
        ConversationSession session = newSession();
        handler.handle("/clear", session, writer);
        verify(sessionStore, times(1)).save(session);
    }

    // -----------------------------------------------------------------------
    // /compact
    // -----------------------------------------------------------------------

    @Test
    void compact_emptySession_printsMessage() {
        ConversationSession empty = new ConversationSession("e", "model");
        SlashCommandHandler.CommandResult result = handler.handle("/compact", empty, writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.HANDLED, result.getAction());
        assertTrue(stringWriter.toString().contains("空"));
        verifyNoInteractions(sessionCompactor);
    }

    @Test
    void compact_nonEmpty_callsCompactorAndReplacesSession() {
        ConversationSession session = newSession();
        ConversationSession compacted = new ConversationSession("c-id", "model");

        com.claw.core.session.CompactionResult cr =
                new com.claw.core.session.CompactionResult("sum", "fmt", compacted, 1);
        when(sessionCompactor.compact(session)).thenReturn(cr);

        SlashCommandHandler.CommandResult result = handler.handle("/compact", session, writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.REPLACE_SESSION, result.getAction());
        assertEquals(compacted, result.getNewSession());
        assertTrue(stringWriter.toString().contains("压缩完成"));
    }

    // -----------------------------------------------------------------------
    // /resume
    // -----------------------------------------------------------------------

    @Test
    void resume_latest_loadsLatestSession() {
        ConversationSession loaded = new ConversationSession("r-id", "model");
        when(sessionStore.loadLatest()).thenReturn(Optional.of(loaded));
        doNothing().when(sessionStore).save(any());

        SlashCommandHandler.CommandResult result = handler.handle("/resume latest", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.REPLACE_SESSION, result.getAction());
        assertEquals(loaded, result.getNewSession());
    }

    @Test
    void resume_noArgs_loadsLatestSession() {
        ConversationSession loaded = new ConversationSession("r-id", "model");
        when(sessionStore.loadLatest()).thenReturn(Optional.of(loaded));
        doNothing().when(sessionStore).save(any());

        SlashCommandHandler.CommandResult result = handler.handle("/resume", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.REPLACE_SESSION, result.getAction());
    }

    @Test
    void resume_byId_loadsById() {
        ConversationSession loaded = new ConversationSession("abc-123", "model");
        when(sessionStore.load("abc-123")).thenReturn(Optional.of(loaded));
        doNothing().when(sessionStore).save(any());

        SlashCommandHandler.CommandResult result = handler.handle("/resume abc-123", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.REPLACE_SESSION, result.getAction());
        assertEquals(loaded, result.getNewSession());
    }

    @Test
    void resume_notFound_printsWarning() {
        when(sessionStore.loadLatest()).thenReturn(Optional.empty());
        doNothing().when(sessionStore).save(any());

        SlashCommandHandler.CommandResult result = handler.handle("/resume", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.HANDLED, result.getAction());
        assertTrue(stringWriter.toString().contains("没有找到"));
    }

    // -----------------------------------------------------------------------
    // /model
    // -----------------------------------------------------------------------

    @Test
    void model_noArgs_showsCurrentModel() {
        handler.handle("/model", newSession(), writer);
        assertTrue(stringWriter.toString().contains("claude-opus-4-7"));
    }

    @Test
    void model_withArg_switchesModel() {
        handler.handle("/model claude-sonnet-4-6", newSession(), writer);
        assertEquals("claude-sonnet-4-6", config.getModel());
        assertTrue(stringWriter.toString().contains("claude-sonnet-4-6"));
    }

    // -----------------------------------------------------------------------
    // /permissions
    // -----------------------------------------------------------------------

    @Test
    void permissions_noArgs_showsCurrentMode() {
        handler.handle("/permissions", newSession(), writer);
        assertTrue(stringWriter.toString().contains("read-only"));
    }

    @Test
    void permissions_withValidArg_switchesMode() {
        handler.handle("/permissions workspace-write", newSession(), writer);
        assertEquals(PermissionMode.WORKSPACE_WRITE, config.getPermissionMode());
        assertTrue(stringWriter.toString().contains("workspace-write"));
    }

    @Test
    void permissions_withFullAccess_switchesMode() {
        handler.handle("/permissions full-access", newSession(), writer);
        assertEquals(PermissionMode.FULL_ACCESS, config.getPermissionMode());
    }

    @Test
    void permissions_withInvalidArg_printsWarning() {
        handler.handle("/permissions invalid-mode", newSession(), writer);
        assertEquals(PermissionMode.READ_ONLY, config.getPermissionMode()); // unchanged
        assertTrue(stringWriter.toString().contains("未知权限模式"));
    }

    // -----------------------------------------------------------------------
    // /cost
    // -----------------------------------------------------------------------

    @Test
    void cost_showsTokensAndCost() {
        handler.handle("/cost", newSession(), writer);
        String out = stringWriter.toString();
        assertTrue(out.contains("输入 token"));
        assertTrue(out.contains("输出 token"));
        assertTrue(out.contains("合计"));
        assertTrue(out.contains("$"));
    }

    // -----------------------------------------------------------------------
    // /status
    // -----------------------------------------------------------------------

    @Test
    void status_showsAllFields() {
        handler.handle("/status", newSession(), writer);
        String out = stringWriter.toString();
        assertTrue(out.contains("claude-opus-4-7"));
        assertTrue(out.contains("read-only"));
        assertTrue(out.contains("test-id"));
    }

    // -----------------------------------------------------------------------
    // /config
    // -----------------------------------------------------------------------

    @Test
    void config_showsConfigFields() {
        handler.handle("/config", newSession(), writer);
        String out = stringWriter.toString();
        assertTrue(out.contains("model"));
        assertTrue(out.contains("permissionMode"));
        assertTrue(out.contains("maxTokens"));
        assertTrue(out.contains("workspaceRoot"));
    }

    // -----------------------------------------------------------------------
    // /version
    // -----------------------------------------------------------------------

    @Test
    void version_showsVersionString() {
        handler.handle("/version", newSession(), writer);
        String out = stringWriter.toString();
        assertTrue(out.contains("claw-java"));
        assertTrue(out.contains("Java"));
    }

    // -----------------------------------------------------------------------
    // Unknown command
    // -----------------------------------------------------------------------

    @Test
    void unknown_command_returnsUnknown() {
        SlashCommandHandler.CommandResult result = handler.handle("/nonexistent", newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.UNKNOWN, result.getAction());
        assertTrue(stringWriter.toString().contains("未知命令"));
    }

    @Test
    void nullInput_returnsUnknown() {
        SlashCommandHandler.CommandResult result = handler.handle(null, newSession(), writer);
        assertEquals(SlashCommandHandler.CommandResult.Action.UNKNOWN, result.getAction());
    }
}
