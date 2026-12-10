# ClickSigns 2.1 for Minecraft 1.21.1

The original 2.1 JAR fails during dedicated server initialization. This pack uses
[the author's dedicated server fix](https://github.com/Clickism/ClickSigns/commit/8a67e6ebe55a2b4d2e09d9fd9c3ed28676ab60f6).
The client and the server use the same archive. The repair preserves the network
protocol and server-side validation. All original entries except the repaired
class are unchanged. The archive includes the adapted source, license and link
to the full upstream sources.

## Rebuild on Windows

Use JDK 21.0.12, Python 3 and the project Gradle cache. From the repository root,
obtain the original [2.1 NeoForge release](https://modrinth.com/mod/clicksigns/version/PAzY6HUK)
and clone the upstream repository so that the commit above is present.
With the original JAR in the current directory and the clone at
`build/clicksigns-upstream`, run the following in PowerShell.

```powershell
./gradlew.bat -I tools/clicksigns/classpath.gradle exportCompileClasspathForPack --no-configuration-cache --offline
python tools/clicksigns/rebuild.py 'ClickSigns-2.1+1.21.1-neoforge.jar' build/clicksigns-upstream build/clicksigns-cp.txt "$env:JAVA_HOME/bin/javac.exe" 'build/ClickSigns-2.1-8a67e6e+1.21.1-neoforge.jar'
```

The script verifies the input and output hashes and refuses to overwrite an existing
output. A second build produced the same SHA-256,
`2d1adf7b3bb65ef2cfb84d98a70af403faa31390b415a785666297dbf0abaf72`.
An isolated dedicated server with NeoForge 21.1.251, Create 6.0.10, Architectury
13.0.11, DragonLib 3.1.0-beta.2 and Create Railways Navigator 0.10.1-beta
reached readiness, placed a road sign, read its block entity and saved the world.
