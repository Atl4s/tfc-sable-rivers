# Publishing

## Release artifact

Upload uild/libs/tfc-sable-rivers-0.1.0.jar.

## Project metadata

- Project name: TFC Sable Rivers
- Version: 0.1.0
- Minecraft: 1.21.1
- Loader: NeoForge
- License: MIT
- Dependencies: NeoForge, Minecraft 1.21.1, Sable 2.0.3+, TerraFirmaCraft 4.1.3+
- Source: https://github.com/Atl4s/tfc-sable-rivers
- Issues: https://github.com/Atl4s/tfc-sable-rivers/issues

## Build

`powershell
.\gradlew.bat clean build
`

The current Gradle build resolves compile-time mod dependencies from a local Minecraft instance. Override paths when needed:

`powershell
.\gradlew.bat clean build -PminecraftInstance="C:/path/to/instance" -PminecraftInstall="C:/path/to/curseforge/Install"
`

## CurseForge / Modrinth release notes for 0.1.0

Initial release.