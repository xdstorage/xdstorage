---
status: done
priority: P0
type: hotfix
---

# 08 CCE: томбстоуны дельты — LinkedList cannot be cast to Set

## Симптом (2026-12-23, репорт Квена через владельца)

`memory_update` с `append_body` падает `ClassCastException: LinkedList cannot be cast to Set`
— стабильно, дважды, на записях с пересекающимися словами (`practice-fourth-layer` id=1009;
свежие записи с новыми стемами проходили). Обход Квена: прямой параграф-райт.

## Корень (трёхслойный)

1. **Источник**: `XdStorageStringTermsDelta.retract()` строил значения через
   `ConcurrentHashMap.newKeySet()` → райтер записывает РАНТАЙМ-класс
   `ConcurrentHashMap$KeySetView` (неинстанцируемый).
2. **Читатель**: фолбэк для неинстанцируемой коллекции — `LinkedList` (форма ПОТЕРЯНА;
   2026-12-19). Хил того раунда чинил только поле-уровень (сеттер), не значения внутри
   `Map<String, Set<String>>`.
3. **Потребители**: каждый `retracted`-значение чеккастится к `Set` — и в `retract()`
   (computeIfAbsent), и на поисковой стороне (`retracted.get(stem)`).

**Утяжеляющая фаза**: сессия до фикса УСПЕШНО ПЕРЕПИСАЛА дельту — фолбэк-LinkedList
попал на диск как честный `java.util.LinkedList` (инстанцируемый: читатель грузит
болезнь верой и правдой, никакого фолбэка не срабатывает). На апокалипсисе на диске:
68 LinkedList + 146 KeySetView + 5879 HashSet. KB-базы болезнь не имеет (дельты нет —
KB писал до L2-jar).

## Фикс (три слоя)

- **A. Источник**: `retract()` → `new LinkedHashSet<>()` (инстанцируемая форма).
- **B. Читатель**: фолбэк по форме записанного класса — `Set.isAssignableFrom(cl)` →
  `LinkedHashSet`, иначе `LinkedList`. Три сайта: `XdStorageYamlBlockContainersReader`,
  `XdStorageDefaultObjectsReader` ×2.
- **C. Санитайзер**: `XdStorageStringTermsDelta.normalizeRetractedShapes()` —
  Collection-значение → LinkedHashSet; вызывается в менеджере при load-at-open
  (`peekDelta`), ДО первого retract. Лечит и записанный LinkedList (единственный
  способ: класс честный, читатель не отличит болезнь от данных).

## Пины (XdStorageDeltaSegmentPinTest, 5/0)

- `reloadedTombstonesStaySets`: больная дельта на диске (KeySetView + записанный
  LinkedList через сырой put) → сырая загрузка: KeySetView→Set (фолбэк), LinkedList
  грузится верой (комментарий честный); `normalizeRetractedShapes` конвертирует ровно
  List-форму; менеджер-уровень: save+update поверх больной дельты — зелёно, поиск корректен.
- `updateTwiceAcrossReopen`: два update с пересекающимся словом через холодный реопен —
  квен-репро на уровне движка.

## Гейты и деплой

engine 2348/0/0 · tools 108/0/0 (чистая пересборка — jar эмбеддит engine: `clean package`
обязателен, обычный `package` взял старьё из resolved-зависимости). Обе цепи
перезапущены на свежем jar; квен-репро на 1009 зелёное дважды; `/fts` находит слова из
добавки; самолечение: дельта-файл консолидируется при ближайшем чекпойнте (в памяти —
уже санитизирована).

## Честные границы

**Релизный 2.3.0 jar на Central несёт болезнь** — фикс поедет с 2.3.1/2.4.0. Локальные
базы вылечены деплоем. Урок для «the writer now canonicalizes»-комментария 2026-12-19:
канонизация должна покрывать и значения внутри Map — поле-уровневый хил их не видит.
