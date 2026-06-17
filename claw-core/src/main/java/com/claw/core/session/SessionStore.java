package com.claw.core.session;

import com.claw.core.exception.ClawException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 会话持久化存储：基于 JSONL 格式，支持增量追加和按 sessionId resume
 * 文件命名规则：{sessionId}.jsonl，存储于 sessionsDir 目录
 */
@Component
public class SessionStore {

    private static final Logger log = LoggerFactory.getLogger(SessionStore.class);

    private final String sessionsDir;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SessionStore(String sessionsDir) {
        this.sessionsDir = sessionsDir;
    }

    /**
     * 将会话所有消息写入 JSONL 文件（覆盖方式，保证数据完整性）
     *
     * @param session 要保存的会话
     */
    public void save(ConversationSession session) {
        Path dir = Paths.get(sessionsDir);
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new ClawException("SESSION_SAVE_ERROR", "创建会话目录失败: " + e.getMessage(), e);
        }

        Path file = dir.resolve(session.getSessionId() + ".jsonl");
        log.debug("保存会话: sessionId={}, messages={}", session.getSessionId(),
            session.getMessages().size());

        // 使用 PrintWriter 逐行写入，确保 JSONL 格式正确
        try (PrintWriter writer = new PrintWriter(
                new OutputStreamWriter(
                    new FileOutputStream(file.toFile()), StandardCharsets.UTF_8))) {
            // 写入会话头记录
            SessionDO header = new SessionDO();
            header.setType("session_start");
            header.setSessionId(session.getSessionId());
            header.setModel(session.getModel());
            header.setTimestamp(java.time.Instant.now().toString());
            writer.println(objectMapper.writeValueAsString(header));

            // 写入各消息记录
            for (SessionDO record : session.getMessages()) {
                writer.println(objectMapper.writeValueAsString(record));
            }
            writer.flush();
        } catch (IOException e) {
            throw new ClawException("SESSION_SAVE_ERROR", "写入会话文件失败: " + e.getMessage(), e);
        }
    }

    /**
     * 按 sessionId 从 JSONL 文件加载会话
     *
     * @param sessionId 会话 ID
     * @return 加载到的会话，若文件不存在则返回 empty
     */
    public Optional<ConversationSession> load(String sessionId) {
        Path file = Paths.get(sessionsDir, sessionId + ".jsonl");
        if (!Files.exists(file)) {
            log.debug("会话文件不存在: {}", file);
            return Optional.empty();
        }

        log.debug("加载会话: sessionId={}", sessionId);
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            ConversationSession session = null;
            String line;

            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                SessionDO record = objectMapper.readValue(line, SessionDO.class);
                if ("session_start".equals(record.getType())) {
                    session = new ConversationSession(record.getSessionId(), record.getModel());
                } else if (session != null) {
                    session.addRecord(record);
                }
            }
            return Optional.ofNullable(session);
        } catch (IOException e) {
            log.warn("加载会话文件失败: {}, 原因: {}", file, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 从绝对路径加载会话（用于 /resume &lt;path&gt;）
     *
     * @param path 绝对路径
     * @return 加载到的会话，若文件不存在或解析失败则返回 empty
     */
    public Optional<ConversationSession> loadFromPath(String path) {
        Path file = Paths.get(path);
        if (!Files.exists(file)) {
            log.debug("指定路径不存在: {}", path);
            return Optional.empty();
        }
        log.debug("从路径加载会话: {}", path);
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            ConversationSession session = null;
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                SessionDO record = objectMapper.readValue(line, SessionDO.class);
                if ("session_start".equals(record.getType())) {
                    session = new ConversationSession(record.getSessionId(), record.getModel());
                } else if (session != null) {
                    session.addRecord(record);
                }
            }
            return Optional.ofNullable(session);
        } catch (IOException e) {
            log.warn("从路径加载会话失败: {}, 原因: {}", path, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 列出所有已保存的会话 ID（按最近修改时间降序）
     *
     * @return session ID 列表（不含 .jsonl 扩展名）
     */
    public List<String> listSessionIds() {
        Path dir = Paths.get(sessionsDir);
        if (!Files.exists(dir)) {
            return Collections.emptyList();
        }
        try {
            List<Path> files = Files.list(dir)
                    .filter(p -> p.toString().endsWith(".jsonl"))
                    .sorted((a, b) -> {
                        try {
                            BasicFileAttributes attrA = Files.readAttributes(a, BasicFileAttributes.class);
                            BasicFileAttributes attrB = Files.readAttributes(b, BasicFileAttributes.class);
                            return attrB.lastModifiedTime().compareTo(attrA.lastModifiedTime());
                        } catch (IOException e) {
                            return 0;
                        }
                    })
                    .collect(Collectors.toList());

            List<String> ids = new ArrayList<>();
            for (Path p : files) {
                String name = p.getFileName().toString();
                ids.add(name.substring(0, name.length() - ".jsonl".length()));
            }
            return ids;
        } catch (IOException e) {
            log.warn("列出会话文件失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 加载最近修改的会话（用于 /resume latest）
     *
     * @return 最近的会话，若无任何保存的会话则返回 empty
     */
    public Optional<ConversationSession> loadLatest() {
        List<String> ids = listSessionIds();
        if (ids.isEmpty()) {
            log.debug("没有已保存的会话");
            return Optional.empty();
        }
        log.debug("加载最近会话: sessionId={}", ids.get(0));
        return load(ids.get(0));
    }
}
