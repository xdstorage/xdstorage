---
title: "[2.3.0][KBAGENTDOCS] Агентские нотисы по KB — плейбук внутри самой базы (kb-playbook id 2000, self-hosting) + секция The KB cycle в AGENT-ACCESS-GUIDE + SUPERSEDES-рёбра на плейбуки плоской эпохи"
labels: [2.3.0-train, P1, kb, docs, agents]
status: done (2026-12-18: kb-playbook id=2000 в живой базе (FTS находит первым хитом), SUPERSEDES-рёбра на 1602/1603, секция The KB cycle в гайде)

## Summary

План владельца, пункт 3: «по твоему усмотрению описание и нотисы как пользоваться
для агентов». Решение — два артефакта, принцип **self-hosting documentation**:
база документирует сама себя, агент читает плейбук тем же memory_read, которым
потом работает.

## 1. kb-playbook (id 2000, в живой базе ~/xdstore-kb)

- написан через СОБСТВЕННЫЙ POST /document (догфудинг глаголов раунда 60);
- содержание: что за база (модель, объёмы), подключение (:9901/mcp, :9900/sse,
  sidecar :18096, xdmcp.sh), маршрут агента (7 шагов: ориентация → поиск →
  чтение → запись → дополнение → граф → задачи), конвенции (slug kebab =
  identity, labels = фасеты, честные kind рёбер), грабли (contains не видит
  тел — FTS; вето дублей slug; add_labels добавляет; legacy = архив);
- labels: playbook, agents, must-read; author: zcode-main.

## 2. Граф помечает устаревшее

mcp-agent-playbook (1602) и mcp-pitfalls-catalogue (1603) описывали плоскую
MemoryEntry-эпоху и мигрировались с устаревшим текстом → kb-playbook ставит
SUPERSEDES-рёбра на оба; в теле плейбука — раздел «кто есть кто» (conventions
133 = живой). Проверено: by_to seek 1602 показывает SUPERSEDES от kb-playbook.

## 3. The KB cycle в AGENT-ACCESS-GUIDE

Компактная секция после The memory pattern: та же семёрка шагов + HTTP-близнецы
+ «первое чтение нового агента = memory_read kb-playbook» + легаси = архив.

## Инцидент раунда (честно)

Аллокатор на разреженном пространстве мигрированных id: Hi-Lo блок выдал
занятый id (101/102), cache-конфликт insert не покрыт ретраем (ретрай = другая
семья отказов). Обход: явный id=2000 в docWrite (honoring добавлен — тот же
контракт, что у generic write); KB-эра id ≥ 2000 = конвенция для новых
документов. → движковая задача в план (аллокатор × разреженные пространства +
покрытие ретраем).

## Приёмка

- [x] kb-playbook в базе: /document?slug=kb-playbook found:true, FTS
      'playbook' → первый хит id=2000
- [x] SUPERSEDES-рёбра 801/802 видны в by_to
- [x] The KB cycle в AGENT-ACCESS-GUIDE
- [x] docWrite honoring явного id

Estimate: 0.5 sess.

## References

- план владельца (пункт 3); 59 (миграция), 60 (KBMCP);
- kb-playbook (id 2000) — сам документ; AGENT-ACCESS-GUIDE § The KB cycle.
