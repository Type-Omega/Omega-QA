# Omega QA

[English](README.md) · [Português](README.pt-BR.md) · **中文**

用于 [Type Omega](https://github.com/Type-Omega) 模组（TypeOmegaCore、GregTech Nexus Addon、Agronomica）的 QA 工具套件，理念参考 GTNH 的 Horizon-QA。完全从零编写，未使用任何 Horizon-QA 代码。

它与 [TypeOmega Lib](https://github.com/Type-Omega/TypeOmega-Lib) 分离为独立模组，确保玩家永远不会加载它：仅用于开发运行、CI 与测试整合包。

## 包含内容

- **GameTest DSL** (`com.typeomega.qa.dsl`)：tick 序列、断言、假玩家、标记位置、按测试隔离的会话。
- **测试装置** (`qa.gt`)：结构、多方块结构与单方块机器装置、临时配方、时间快进。
- **全量扫描** (`qa.sweeps`)：从预览图成型、配方内容、tooltip 规范、`en_us`/`pt_br`/`zh_cn` 本地化名称、禁用品牌词、配方查询冲突、进度快照导出。
- **报告** (`qa.report`)：原子写入 JUnit XML、JSON 与摘要。参数：`-Domegaqa.reportDir`、`omegaqa.junitFile`、`omegaqa.jsonFile`、`omegaqa.summaryFile`、`omegaqa.tests`、`omegaqa.exportSnapshot`、`omegaqa.timings`。
- **性能分析** (`qa.perf`)：tick 延迟采样器（avg/p95/p99）、方块实体耗时峰值分析器、内存快照、`/omegaqa bench multi <machine> <count> <ticks>`。
- **QA 手杖** (`omegaqa:omega_wand`)：框选区域、标记位置、导出结构及 `@GameTest` 骨架；在世界中绘制失败高亮叠加层。
- **兼容桥接**：面向 AE2、EMI 和 FTB Teams（仅在对应模组加载时启用），以及供其他模组实现的 SPI (`qa.spi`)。

## 在模组中使用

```gradle
repositories { maven { url = 'https://type-omega.github.io/maven/' } }
dependencies {
    modCompileOnly("com.typeomega:omega-qa:${omegaqa_version}")   // tests that use the DSL
    modRuntimeOnly("com.typeomega:omega-qa:${omegaqa_version}")   // dev/gametest runs only
}
```

需要 TypeOmega Lib 0.8.0 或更高版本（存在 TypeOmega Lib 0.8.3+ 时支持 `@HeavyTest` / `TestBatches.HEAVY` 检测）。

### GameTest 耗时报告

如需记录每个测试的耗时（tick 与实际毫秒数）、最慢的前 20 个测试、按类/批次的合计以及标记为 heavy 的测试（`TestBatches.HEAVY` / `@HeavyTest`），请在 ModDevGradle `legacyForge` 的 `gameTestServer` 运行配置中设置 `omegaqa.timings=<file.json>`：

```groovy
legacyForge {
    runs {
        gameTestServer {
            type = "gameTestServer"
            sourceSet = sourceSets.main
            systemProperty('forge.enabledGameTestNamespaces', project.mod_id)
            systemProperty('omegaqa.timings', file('build/reports/omegaqa/timings.json').absolutePath)
            // Optional: forward -Domegaqa.* JVM properties passed on the Gradle command line
            System.getProperties().each { k, v ->
                if (k.toString().startsWith('omegaqa.')) {
                    systemProperty(k.toString(), v.toString())
                }
            }
        }
    }
}
```

随后运行完整测试套件（包含 heavy 测试）：

```bash
./gradlew runGameTestServer -Ptests=all
```

这会生成 `build/reports/omegaqa/timings.json` 及对应的文本摘要 `build/reports/omegaqa/timings.txt`。未设置 `omegaqa.timings` 时不会写入文件。

## 构建

`./gradlew build`（单元测试）、`./gradlew runGameTestServer`（自身 GameTest）、`./gradlew runData`（语言文件）。

发布：推送 `vX.Y.Z` 标签；组织 Maven 会自动收录 jar。
