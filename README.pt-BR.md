# Omega QA

[English](README.md) · **Português** · [中文](README.zh-CN.md)

Kit de QA para os mods do [Type Omega](https://github.com/Type-Omega) (TypeOmegaCore, GregTech Nexus Addon, Agronomica), no espírito do Horizon-QA do GTNH. Escrito do zero; nenhum código do Horizon-QA é usado.

É um mod separado do [TypeOmega Lib](https://github.com/Type-Omega/TypeOmega-Lib) para que os jogadores nunca o carreguem: pertence apenas a execuções de dev, CI e packs de teste.

## O que inclui

- **GameTest DSL** (`com.typeomega.qa.dsl`): sequências de ticks, asserções, fake players, posições rotuladas, sessões por teste.
- **Rigs** (`qa.gt`): rigs de estrutura, multiblock e máquina, receitas temporárias, avanço de tempo.
- **Sweeps** (`qa.sweeps`): formação a partir do preview, conteúdo de receitas, contrato de tooltips, nomes em en_us/pt_br/zh_cn, termos de marca proibidos, conflitos de busca de receitas, exportação de snapshot de progressão.
- **Relatórios** (`qa.report`): JUnit XML, JSON e resumo, escritos atomicamente. Flags: `-Domegaqa.reportDir`, `omegaqa.junitFile`, `omegaqa.jsonFile`, `omegaqa.summaryFile`, `omegaqa.tests`, `omegaqa.exportSnapshot`, `omegaqa.timings`.
- **Perf** (`qa.perf`): amostrador de latência de tick (avg/p95/p99), profiler de picos de block entities, snapshot de memória, `/omegaqa bench multi <machine> <count> <ticks>`.
- **QA wand** (`omegaqa:omega_wand`): seleciona uma região, rotula posições, exporta uma estrutura mais um esqueleto `@GameTest`; overlays de falha no mundo.
- **Pontes de compatibilidade** para AE2, EMI e FTB Teams (ativas apenas quando o mod está carregado) e SPIs implementadas por outros mods (`qa.spi`).

## Uso em um mod

```gradle
repositories { maven { url = 'https://type-omega.github.io/maven/' } }
dependencies {
    modCompileOnly("com.typeomega:omega-qa:${omegaqa_version}")   // tests that use the DSL
    modRuntimeOnly("com.typeomega:omega-qa:${omegaqa_version}")   // dev/gametest runs only
}
```

Requer TypeOmega Lib 0.8.0 ou mais recente (a detecção de `@HeavyTest` / `TestBatches.HEAVY` usa TypeOmega Lib 0.8.3+ quando presente).

### Relatório de tempos de GameTest

Para registrar a duração por teste (ticks e ms reais), os 20 testes mais lentos, totais por classe/batch e testes marcados como heavy (`TestBatches.HEAVY` / `@HeavyTest`), defina `omegaqa.timings=<file.json>` na configuração `gameTestServer` do ModDevGradle `legacyForge`:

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

Depois execute a suíte completa (incluindo testes heavy) com:

```bash
./gradlew runGameTestServer -Ptests=all
```

Isso grava `build/reports/omegaqa/timings.json` e o resumo em texto `build/reports/omegaqa/timings.txt`. Sem `omegaqa.timings`, nada é gravado.

## Compilação

`./gradlew build` (testes unitários), `./gradlew runGameTestServer` (seus próprios GameTests), `./gradlew runData` (lang).

Releases: faça push de uma tag `vX.Y.Z`; o Maven da organização coleta o jar automaticamente.
