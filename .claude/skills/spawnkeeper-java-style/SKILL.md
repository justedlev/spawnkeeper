---
name: spawnkeeper-java-style
description: Code style cheat sheet for Spawnkeeper's Java code, covering Optional, Stream, and Vavr Try chains, record layout, Lombok, and loops. Use when writing, refactoring, or reviewing Java code in this repository.
---

# Spawnkeeper Java style

A short form of the [code style in the development guide](../../../docs/development.md#code-style), which explains the
reasons and wins if the two differ. Apply it to code you write or change. Do not reformat unrelated code.

## Choose the form

| Situation | Use |
|---|---|
| A method may find nothing | Return `Optional` |
| A field, parameter, or record component may be missing | `null`, and say so in its comment |
| A loop only filters, maps, or collects | `Stream` |
| A loop throws a checked exception, stops early, or tracks several values | Keep the loop |
| One type of exception has a default value | Vavr `Try` with `recover` and `get` |
| Several exception types, or the caller handles the error | `try`/`catch` |
| Saving, copying, deleting, backing up, or restoring files | Plain loops and `try`/`catch` |
| Immutable data | `record` |

## Optional

Write one chain of methods from the source to the final value:

```java
// Wrong
Optional<byte[]> content = Archives.read(jar, name);
return content.isPresent() ? new String(content.get(), StandardCharsets.ISO_8859_1) : "";

// Right
return Archives.read(jar, name)
        .map(content -> new String(content, StandardCharsets.ISO_8859_1))
        .orElse("");
```

- Steps are `filter`, `map`, and `flatMap`. End with `orElse`, `orElseGet`, `orElseThrow`, or `ifPresentOrElse`.
- Keep `isPresent` and `get` only if the next step throws a checked exception.
- Use `if` for a simple condition. Do not create an `Optional` only to have a chain.

## Try

Write one chain of methods, always with one operation per line, except inside a lambda:

```java
// Wrong
return Try.of(() -> Files.isRegularFile(Path.of(path))).recover(InvalidPathException.class, e -> false).get();

// Right
return Try.of(() -> Path.of(path))
        .map(Files::isRegularFile)
        .recover(InvalidPathException.class, e -> false)
        .get();
```

If the result may be missing, continue as an `Optional` in the same chain:

```java
return Try.of(() -> KeyCombination.valueOf(name))
        .map(Optional::of)
        .recover(IllegalArgumentException.class, e -> Optional.empty())
        .get();
```

- `of` contains only the first call that can fail. Every further step is a `map`, or a `mapTry` if it throws a checked
  exception.
- `recover` names the exact exception, and `get` throws every other one again.
- Do not use `getOrElse`, `getOrNull`, `toJavaOptional`, or `toJavaStream`: they hide every exception. Only
  `BackupSchedule` does.

## Streams

A chain that fits on one line may stay there. Otherwise, every operation has its own line, and the source stays on the
first one:

```java
return mods.stream()
        .filter(mod -> mods.stream().anyMatch(other -> other != mod && other.sharesIdWith(mod)))
        .map(ModFile::name)
        .collect(Collectors.toCollection(TreeSet::new));
```

- Prefer a method reference if a lambda only passes its arguments on.
- Close streams over files, such as those of `Files.list`.

## Records

One line if the header fits into 120 characters. Otherwise, one component per line, and `) {` on its own line:

```java
public record CopyPlan(
        List<ModFile> selected,
        List<ModFile> dependencies,
        Map<String, Set<String>> missing,
        Set<String> conflicts
) {
```

## Lombok

- `@RequiredArgsConstructor` for constructors that only assign fields, and `@Getter` for accessors without logic.
- `@NoArgsConstructor(access = AccessLevel.PRIVATE)` for classes with only static methods, not `@UtilityClass`.
- No `@SneakyThrows`: `lombok.config` forbids it.

## Before you finish

- Remove imports that are no longer used.
- Run `./mvnw -B verify`. There is no formatter or linter that checks this style.
