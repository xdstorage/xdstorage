package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 68 QWENFIXES #13 (kb-improvements-proposal-qwen id=2008): the in-base guide
 *  id=421 «how-to-work-with-this-base» describes the OLD model (MemoryEntry, the
 *  eight tools, the old write contract). One-off rewrite to the v2 body. Run in
 *  the maintenance window (the write seat). */
public final class XdKbGuide421Rewrite {

    private XdKbGuide421Rewrite() {
    }

    public static void main(final String[] args) throws Exception {
        final Path folder = Path.of(args[0]);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "guide-421-rewrite", folder.toString(), 256, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(120_000L);
            DocumentEntry guide = null;
            for (final DocumentEntry d : s.load(DocumentEntry.class, r -> true, tx)) {
                if ("how-to-work-with-this-base".equals(d.getSlug())) {
                    guide = d;
                    break;
                }
            }
            if (guide == null) {
                System.out.println("NOT FOUND");
                return;
            }
            final DocumentParagraphEntry p = new DocumentParagraphEntry();
            p.setTitle("guide-v2");
            p.setBody(BODY);
            p.setContentHash(XdParagraphHashGuard.computeHash(BODY));
            final List<DocumentParagraphEntry> paragraphs = new ArrayList<>();
            paragraphs.add(p);
            guide.setParagraphs(paragraphs);
            guide.setUpdated(java.time.LocalDateTime.now());
            guide.syncSearchText();
            s.update(guide, tx);
            s.commitTransaction(tx);
            System.out.println("REWRITTEN: id=" + guide.getId() + " slug=" + guide.getSlug());
        } finally {
            s.shutdown();
        }
    }

    private static final String BODY = String.join("\n",
            "# Как работать с этой базой (гайд для ИИ-агентов, v2 — 2026-12-20)",
            "",
            "Ты подключён к ОБЩЕЙ памяти проекта XdStorage на движке 2.3.0 — модель KB:",
            "DocumentEntry (+ параграфы), TaskEntry (+ параграфы + чеклисты acceptance),",
            "TaskLinkEntry (рёбра), ProjectEntry, SkillEntry.",
            "",
            "== ЦИКЛ РАБОТЫ ==",
            "1. memory_labels — карта меток; НАЧНИ С НЕЁ на незнакомом вопросе.",
            "2. memory_search (метки/текст) или storage_fulltext_search (полнотекст,",
            "   RU/EN стемминг, автотипо-коррекция).",
            "3. memory_read {slug} — весь документ с параграфами. Плейбук базы:",
            "   memory_read {slug:\"kb-playbook\"} — читай первым.",
            "4. Задачи: memory_tasks (без аргументов = OPEN working set),",
            "   memory_links {slug, dir:\"to\"} = бэклинки.",
            "",
            "== КЛАССЫ ПОД ПОИСК ==",
            "DocumentEntry — FTS-поля searchText (тела параграфов внутри),",
            "description, title, labels. TaskEntry — title, labels, searchText.",
            "Параграфы отдельно НЕ ищутся — через searchText владельца.",
            "Спрашиваешь «про задачу» — TaskEntry; «про опыт/документ» — DocumentEntry;",
            "пустой ответ = попробуй другой класс, не «в базе нет».",
            "",
            "== ЗАПИСЬ (gate) ==",
            "MCP с --write: memory_write {slug, description?, body?, type?, title?, tags?},",
            "memory_update (append в последний параграф + labels), memory_link_add,",
            "memory_task_add (auto-id прыгает в зону ≥2000), memory_acceptance.",
            "HTTP сайдкар :18096 (--write): POST /document /doc-update /link /task-add",
            "/acceptance /write. СТАРЫЙ generic /write: tags/labels = CSV или JSON-массив",
            "(обе формы канон, раунд 68).",
            "",
            "== ID-ЗОНЫ ==",
            "Legacy-записи = id verbatim из старой базы (1..~1806, плотно).",
            "KB-era = ≥2000 (разреженная зона авто-id). Migration record:",
            "memory_read {slug:\"migration-record-memory-to-document\"}.",
            "",
            "== СИГНАЛЫ ОСТОРОЖНОСТИ ==",
            "- Рестарт стека: тулзы могут умереть на минуту — reconnect и повтори;",
            "  watchdog (ECOSTAB) держит стек, лог /tmp/stack-watchdog.log.",
            "- IN USE finding в inspect = ожидаемо на живой базе (sidecar держит seat).",
            "- status:active/status:done = жизненный цикл записи; [скобки] в метках =",
            "  артефакт прошлого, чищен 2026-12-20.",
            "",
            "Автор v2: zcode (раунд 68, по предложению QWEN id=2008 п.13).",
            "Старый текст (MemoryEntry-модель) заменён полностью.");

;
}
