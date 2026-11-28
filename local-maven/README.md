# local-maven

Hand-populated Maven repository used as the **first** dependency source in
`repositories.gradle` (see `LocalDependencyMirror`).

## Why this exists

EMI used to be published at `https://maven.terraformersmc.com/releases/`. That host now
answers every request with

```
301 Moved Permanently
Location: https://repo.sleeping.town/...
```

Gradle runs on the JVM, and on some machines (local DNS proxy / fake-IP setups) the JVM
cannot complete a TLS handshake with `repo.sleeping.town`, while other HTTP clients such
as `curl` or Windows `schannel` can. When that happens the whole `:compileClasspath`
resolution fails with:

```
Could not resolve dev.emi:emi-forge:1.0.5+1.20.1.
Caused by: javax.net.ssl.SSLHandshakeException: Remote host terminated the handshake
```

Because ForgeGradle resolves *all* obfuscated origin artifacts in one shared configuration,
that single failure makes **every** `fg.deobf(...)` dependency look unresolvable, which
aborts `compileJava` — and therefore `runClient` — before anything else can happen.

## What is inside

`dev/emi/emi-forge/1.0.5+1.20.1/` holds a byte-for-byte copy of the three files the
upstream maven serves:

| File | Purpose |
| --- | --- |
| `emi-forge-1.0.5+1.20.1.pom` | tiny descriptor, declares no transitive dependencies |
| `emi-forge-1.0.5+1.20.1.jar` | the mod jar (`implementation`) |
| `emi-forge-1.0.5+1.20.1-api.jar` | the `:api` classified API jar (`compileOnly`) |

The version must stay in sync with `emi_version` in `gradle.properties`.

`org/spongepowered/mixin/0.8.7/` holds the Mixin module Gradle needs for the
`annotationProcessor "org.spongepowered:mixin:${mixin_version}:processor"` declaration in
`dependencies.gradle`. `repo.spongepowered.org` also answers very slowly from here, so the
processor jar is mirrored as well:

| File | Purpose |
| --- | --- |
| `mixin-0.8.7.pom` | module descriptor |
| `mixin-0.8.7.jar` | main artifact |
| `mixin-0.8.7-processor.jar` | the annotation processor (`:processor` classifier) |

The version must stay in sync with `mixin_version` in `gradle.properties`.

## Refreshing / removing

Re-download with any client that can reach the migrated maven (note the `-L` to follow the
redirect), for example:

```powershell
$base = "https://maven.terraformersmc.com/releases/dev/emi/emi-forge/1.0.5+1.20.1"
$dst  = "local-maven/dev/emi/emi-forge/1.0.5+1.20.1"
foreach ($f in "emi-forge-1.0.5+1.20.1.pom",
               "emi-forge-1.0.5+1.20.1.jar",
               "emi-forge-1.0.5+1.20.1-api.jar") {
    curl.exe -L --max-time 120 -o "$dst/$f" "$base/$f"
}
```

On a machine where the JVM *can* reach `https://repo.sleeping.town`, this directory is
unnecessary: delete it and the remote (`TerraformersMC`) entry takes over. The directory is
safe to keep in version control, and safe to add to `.gitignore` if you would rather not
track the binaries.

## Rebuilding the Mixin mirror

```powershell
$base = "https://repo.spongepowered.org/repository/maven-public/org/spongepowered/mixin/0.8.7"
$dst  = "local-maven/org/spongepowered/mixin/0.8.7"
foreach ($f in "mixin-0.8.7.pom", "mixin-0.8.7.jar", "mixin-0.8.7-processor.jar") {
    curl.exe -L --max-time 180 -o "$dst/$f" "$base/$f"
}
```
