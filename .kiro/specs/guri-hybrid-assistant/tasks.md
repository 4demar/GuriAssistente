# Implementation Plan: G.U.R.I. Hybrid Assistant

## Overview

Plano incremental em Kotlin 2.x para o app Android `br.com.ademar.guri`, seguindo o design (Clean Architecture + MVVM, Hilt, módulo `:domain` JVM puro e módulo `:app` Android). A ordem é: configuração do Gradle e do manifesto, modelos e interfaces do domínio, lógica pura com testes de propriedade (Kotest Property), persistência, voz, cliente Gemini REST com Function Calling, ações no dispositivo, motor local MediaPipe, `HybridAssistantRepositoryImpl`, casos de uso e ViewModels, UI em Compose e, por fim, integração. Cada etapa termina ligada ao código anterior, sem código órfão. Testes de propriedade usam no mínimo 100 iterações e o comentário `// Feature: guri-hybrid-assistant, Property {n}: {texto}`.

## Tasks

- [x] 1. Configurar o projeto Gradle, o manifesto e o esqueleto do app
  - [x] 1.1 Criar a estrutura Gradle com Version Catalog e os módulos `:app` e `:domain`
    - Criar `settings.gradle.kts`, `build.gradle.kts` raiz, `gradle.properties`, Gradle Wrapper e `gradle/libs.versions.toml` como fonte única de versões de dependências e plugins
    - Declarar no catálogo: Kotlin 2.x, plugin do compilador Compose, AGP, Hilt, KSP, Room, DataStore Preferences, Ktor Client (core, OkHttp, content-negotiation, mock), kotlinx.serialization, kotlinx-coroutines (core, android, test), MediaPipe `tasks-genai`, Compose BOM + Material 3, Navigation Compose, Lifecycle (ViewModel, process), JUnit 5, Kotest Property, Turbine, MockK, Konsist, Robolectric, Espresso-Intents
    - `:domain` com plugin `kotlin("jvm")`, sem dependências Android, com `java-test-fixtures` habilitado
    - `:app` com `namespace` e `applicationId` `br.com.ademar.guri`, `minSdk = 29`, `targetSdk` exigido pelo Google Play (35 ou 36), Compose habilitado, KSP para Room e Hilt, JUnit 5 na JVM
    - Nenhum número de versão escrito direto nos scripts dos módulos
    - _Requirements: 17.1, 15.11, 17.2_

  - [x] 1.2 Criar o manifesto e os recursos XML de rede e backup
    - Declarar `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `RECORD_AUDIO`, `CALL_PHONE`, `READ_CONTACTS`, `POST_NOTIFICATIONS`; nenhuma outra permissão perigosa e sem `CAMERA`
    - Declarar `<queries>` para apps com launcher (`ACTION_MAIN`/`CATEGORY_LAUNCHER`), `RecognitionService`, `TTS_SERVICE`, `com.whatsapp` e `com.whatsapp.w4b`
    - Criar `network_security_config.xml` com `cleartextTrafficPermitted="false"`
    - Definir `android:allowBackup="false"`, `backup_rules.xml` e `data_extraction_rules.xml` excluindo `database/`, `datastore/` e `models/`
    - _Requirements: 14.5, 14.6, 16.3, 16.4_

  - [x] 1.3 Criar `GuriApplication`, `MainActivity` mínima e os utilitários de `core`
    - `GuriApplication` com `@HiltAndroidApp` e implementação de `ComponentCallbacks2` (encaminhamento de `onTrimMemory` será ligado na tarefa 13.8)
    - `MainActivity` com `@AndroidEntryPoint` e `setContent` provisório
    - `core/coroutines/DispatcherProvider` (io, default, main, localInference) e `di/AppModule` que o provê
    - `core/log/SafeLogger` que, em release, não registra API Key, textos de conversa nem números de telefone
    - _Requirements: 17.3, 15.9, 16.2_

- [x] 2. Definir modelos e interfaces do domínio
  - [x] 2.1 Criar os modelos do domínio e o `TextNormalizer` no módulo `:domain`
    - `core/text/TextNormalizer` (minúsculas, sem acentos, espaços colapsados, trim) e `core/result/Outcome`
    - `domain/model`: `AssistantMode`, `Role`, `ChatMessage`, `AssistantReply` (`Text`, `Empty`), `ReplyNotice`, `DeviceAction` (todas as 12 ações com `toolName`), `SettingsScreen`, `DeviceActionResult` (`Success`, `Failure`, `Candidates`), `ActionData`, `ChargingState`, `NetworkType`, `NetworkStatus`, `Candidate`, `FailureReason`, `InstalledApp`, `CallTarget`, `PendingConfirmation`, `SettingsSnapshot`, `LocalModelInfo`, `FallbackCause`, `VoiceState`, `ToolDefinition`
    - _Requirements: 6.6, 8.1, 8.17, 10.1, 3.5, 13.1, 16.7_

  - [x] 2.2 Criar as interfaces de repositório e de fontes de dados no domínio
    - `HybridAssistantRepository`, `CloudLlmDataSource` (+ `CloudRequest`, `CloudResult`, `ConnectionTestResult`), `LocalLlmDataSource` (+ `LocalRequest`, `LocalResult`, `LocalError`, `LoadFailureCause`), `ConnectivityMonitor`, `ConversationMemory` (`CAPACITY = 10`), `SettingsRepository`, `ApiKeyStore` (+ `ApiKeyState`, `ApiKeySaveResult`, `ApiKeyReadResult`), `ModelManager` (+ `SelectedFile`, `ImportProgress`), `DeviceActionExecutor` (+ `ActionOrigin`), `ConfirmationGateway` (+ `ConfirmationOutcome`), `OfflineIntentParser` (+ `ParseResult`, `InvalidReason`), `ResponseSanitizer`, `Clock`
    - Interfaces de voz e permissões: `SttEngine`, `TtsEngine`, `WakeWordDetector`, `PermissionManager` com seus tipos de evento e estado
    - _Requirements: 17.2, 17.4, 6.6, 5.3, 7.1, 8.18_

  - [x] 2.3 Criar fakes e geradores de teste em `:domain` (`testFixtures`)
    - `FakeCloudLlmDataSource` (sequência programável de resultados e atrasos), `FakeLocalLlmDataSource`, `FakeConnectivityMonitor` (contador de consultas), `InMemoryConversationMemory`, `FakeDeviceActionExecutor`, `FakeSettingsRepository`, `FakeApiKeyStore`, `FakeConfirmationGateway`, `FakeClock`
    - `Arb`s do Kotest para `ChatMessage`, `DeviceAction` com parâmetros válidos e inválidos, textos com e sem Markdown, sequências de `CloudResult` e números de telefone
    - _Requirements: 17.4, 17.6_

- [x] 3. Implementar sanitização de respostas e persona
  - [x] 3.1 Implementar `MarkdownDetector` e `MarkdownResponseSanitizer`
    - Remover cercas de blocos de código, código inline, links `[t](u)` → `t`, cabeçalhos `#`, marcadores de lista, separadores e `|` de tabela, ênfase `**`/`__`/`*`/`_`, na ordem do design
    - Normalizar espaços só nas linhas que tiveram marcação removida, para garantir identidade em texto sem Markdown
    - _Requirements: 1.6, 1.7_

  - [x]* 3.2 Escrever teste de propriedade da remoção de Markdown
    - **Property 2: Sanitizador remove Markdown preservando as palavras**
    - **Validates: Requirements 1.6**

  - [x]* 3.3 Escrever teste de propriedade de identidade e idempotência do sanitizador
    - **Property 3: Sanitizador é identidade em texto sem Markdown e idempotente**
    - **Validates: Requirements 1.7**

  - [x] 3.4 Implementar `PersonaPrompt` com `BASE`, `OFFLINE_SUFFIX` e `forMode`
    - Texto com: só pt-BR; tom parceiro, ágil, prestativo e levemente descontraído; expressões do sul com no máximo 1 gíria; até 3 frases de até 25 palavras salvo Detailed_Request; proibição explícita de asteriscos, sublinhados, `#`, marcadores, tabelas, blocos de código e links `[texto](endereço)`; uso de ferramentas para ações no celular
    - `forMode(OFFLINE_EDGE)` apenas acrescenta o sufixo ao final de `BASE`
    - _Requirements: 1.1, 1.2, 1.3, 1.4, 1.5_

  - [x]* 3.5 Escrever testes unitários do conteúdo da persona
    - Verificar a presença de cada instrução obrigatória e que `forMode(OFFLINE_EDGE)` começa com `BASE`
    - _Requirements: 1.2, 1.3, 1.4, 1.5_

- [x] 4. Implementar o parser de intenções offline
  - [x] 4.1 Implementar `PtBrTimeParser`
    - Horários: `HH:MM`, `HHhMM`, `HHh`, "H e meia", "H e quinze", "meio-dia", "meia-noite", números por extenso de zero a cinquenta e nove, "da manhã/da tarde/da noite"
    - Durações: "N segundos/minutos/horas", "N hora(s) e M", "meia hora", "daqui a ..."
    - Limites 00:00–23:59 e 1–86.400 s; fora disso, `OUT_OF_RANGE`; `Regex` compilados uma vez
    - _Requirements: 9.2, 9.5, 9.8_

  - [x] 4.2 Implementar `RegexOfflineIntentParser`
    - Normalizar com `TextNormalizer` e aplicar regras na ordem: alarme, timer, ligação, WhatsApp, lanterna, bateria, rede, data/hora, Wi-Fi, Bluetooth, configurações (com sinônimos), abrir app
    - Retornar `Action`, `InvalidParameter(acao, parametro, MISSING|OUT_OF_RANGE)` ou `NoIntent`
    - _Requirements: 9.1, 9.2, 9.5, 9.7, 9.8_

  - [x]* 4.3 Criar `PhraseGenerator` de teste e o teste de propriedade de ida e volta do parser
    - Gerar frases-modelo por `DeviceAction` com variação aleatória de maiúsculas e acentos
    - **Property 16: Ida e volta do parser de intenções offline**
    - **Validates: Requirements 9.1, 9.2, 9.5, 9.6**

  - [x]* 4.4 Escrever testes unitários de exemplos do parser
    - "7 e meia" → 07:30, "às 18h30" → 18:30, "daqui a 10 minutos" → 600 s, "1 hora e 15" → 4.500 s, "às 25h" → `InvalidParameter`, texto livre → `NoIntent`
    - _Requirements: 9.5, 9.8_

- [x] 5. Implementar validadores e utilitários puros do domínio
  - [x] 5.1 Implementar `DeviceActionValidator` e `ResultDescriptions`
    - Validar hora 0–23, minuto 0–59, duração 1–86.400 s, rótulo até 100 caracteres, presença de contato ou número em ligação/WhatsApp
    - `ResultDescriptions` gera descrições pt-BR não vazias com truncamento seguro em 500 caracteres
    - _Requirements: 8.7, 8.17, 8.20_

  - [x]* 5.2 Escrever teste de propriedade de rejeição de parâmetros fora dos limites
    - Cobrir parser (`InvalidParameter`) e `DeviceActionValidator`
    - **Property 17: Parâmetros fora dos limites são rejeitados**
    - **Validates: Requirements 8.7, 8.20, 9.8**

  - [x] 5.3 Implementar `AppNameMatcher`
    - Igualdade normalizada primeiro, depois "contém"; `Single`, `Ambiguous` (até 5, ordem alfabética) ou `NotFound(query)`
    - _Requirements: 8.2, 8.3, 8.4_

  - [x]* 5.4 Escrever teste de propriedade da correspondência de nomes de apps
    - **Property 19: Correspondência de nome de aplicativo**
    - **Validates: Requirements 8.2, 8.3, 8.4**

  - [x] 5.5 Implementar `PhoneNumberNormalizer.toWhatsAppNumber`
    - Tratar `+`, `00`, prefixos de tronco e operadora; acrescentar o código da região; resultado com 8–15 dígitos ou `null`
    - _Requirements: 8.11_

  - [x]* 5.6 Escrever teste de propriedade da normalização de número para WhatsApp
    - **Property 20: Normalização do número para WhatsApp**
    - **Validates: Requirements 8.11**

  - [x] 5.7 Implementar `ApiKeyValidator` e `ApiKeyMasker`
    - Trim, `EMPTY`, `TOO_LONG` (> 256), `Valid(trimmed)`; máscara com mesmo comprimento revelando no máximo `min(4, len/2)` últimos caracteres
    - _Requirements: 11.2, 11.5, 11.6_

  - [x]* 5.8 Escrever teste de propriedade da validação e da máscara da API Key
    - **Property 24: Validação e máscara da API Key**
    - **Validates: Requirements 11.2, 11.5, 11.6**

  - [x] 5.9 Implementar `ModelImportValidator.precheck` e `SizeFormatter`
    - Ordem: extensão `.task`/`.bin` → máximo 1.610.612.736 bytes → espaço livre (tamanho + 209.715.200) → alerta acima de 1.288.490.189 bytes → `Accept`
    - `SizeFormatter`: "N MB" abaixo de 1 GiB, "N,NN GB" a partir de 1 GiB, base 1024
    - _Requirements: 12.3, 12.4, 12.5, 12.9, 12.12, 15.2, 15.3, 15.4_

  - [x]* 5.10 Escrever teste de propriedade da pré-verificação de importação
    - **Property 26: Pré-verificação de importação de modelo**
    - **Validates: Requirements 12.3, 12.4, 12.5, 15.2, 15.3, 15.4**

  - [x]* 5.11 Escrever teste de propriedade da formatação de tamanho
    - **Property 27: Formatação de tamanho**
    - **Validates: Requirements 12.9, 12.12**

- [x] 6. Implementar janela de contexto e políticas de estado
  - [x] 6.1 Implementar `ContextWindowBuilder`
    - Persona + mensagem atual sempre; sufixo contíguo mais recente do histórico que couber em `maxTokens - reservedForOutput`; `PersonaAndMessageTooLong` quando persona + mensagem não couberem
    - _Requirements: 7.7, 7.11, 10.5_

  - [x]* 6.2 Escrever teste de propriedade da janela de contexto
    - **Property 13: Janela de contexto local**
    - **Validates: Requirements 7.7, 7.11, 10.5**

  - [x] 6.3 Implementar `TrimMemoryPolicy` e `FallbackPolicy`
    - `shouldUnload(level) = level == 10 || level == 15 || level >= 20`
    - `FallbackPolicy` com `StateFlow<AssistantMode>`, `onForcedOffline`, `onCloudSuccess`, `onFallbackTrigger`, `onLocalWithoutCloudAttempt` e `consumeNotice` (aviso só uma vez por período iniciado por fallback)
    - _Requirements: 6.6, 6.8, 6.9, 6.11, 6.12, 6.15, 7.4_

  - [x]* 6.4 Escrever testes unitários de `FallbackPolicy` e `TrimMemoryPolicy`
    - Transições de modo, religamento do aviso só após recuperação, offline forçado zerando `noticePending`, níveis 5, 10, 15, 20, 40
    - _Requirements: 6.8, 6.9, 6.11, 6.12, 7.4_

- [~] 7. Checkpoint - Lógica de domínio
  - Ensure all tests pass, ask the user if questions arise.

- [x] 8. Implementar a persistência
  - [x] 8.1 Criar `GuriDatabase`, entidades e DAOs do Room
    - `MessageEntity` (índice em `timestamp_millis`) e `LocalModelEntity`; `MessageDao` com `observeAll`, `insert`, `trimTo`, `insertAndTrim` em `@Transaction` e `clear`; `LocalModelDao`
    - Abertura que captura `SQLiteException`/`IllegalStateException`, apaga e recria o banco; migrações explícitas, sem `fallbackToDestructiveMigration` em release
    - _Requirements: 10.1, 10.3, 10.7, 12.9_

  - [x] 8.2 Implementar `RoomConversationMemory`
    - `append` com `insertAndTrim(keep = 10)`, `restore`, `snapshot`, `clear`, `Flow` cronológico
    - Descartar linhas com `role`/`mode` desconhecidos; espelho em memória (`MutableStateFlow`) usado quando a gravação falha, com log sem texto sensível
    - _Requirements: 10.1, 10.3, 10.4, 10.6, 10.7, 10.8, 10.9_

  - [x]* 8.3 Escrever teste de propriedade da capacidade da memória
    - Banco Room em memória (Robolectric)
    - **Property 11: Memória mantém as min(N, 10) mais recentes em ordem**
    - **Validates: Requirements 10.3, 10.4**

  - [x]* 8.4 Escrever teste de propriedade de ida e volta das mensagens
    - **Property 12: Ida e volta da persistência de mensagens**
    - **Validates: Requirements 10.1, 10.10**

  - [x] 8.5 Implementar `DataStoreSettingsRepository`
    - Chaves `forced_offline`, `wake_word_enabled`, `background_listening_enabled`, `privacy_consent_accepted`, `active_model_id`, `theme`; padrões desligados; `ReplaceFileCorruptionHandler { emptyPreferences() }`
    - _Requirements: 3.5, 12.10, 12.13, 13.1, 16.7_

  - [x] 8.6 Implementar `SymmetricCipher`, `AesGcmCipher` e `KeystoreApiKeyStore`
    - Chave Keystore `guri_api_key_aes` (AES-256, GCM, sem padding, IV aleatório); IV + ciphertext em Base64 em `secure.preferences_pb`, gravados juntos num único `edit {}` só após cifrar com sucesso
    - Falha de decifragem apaga os valores e retorna `Corrupted`; estado mascarado via `ApiKeyMasker`; nenhuma chave fixa no código
    - _Requirements: 11.3, 11.7, 11.9, 16.1, 16.9, 16.10_

  - [x]* 8.7 Escrever teste de propriedade da cifra da API Key
    - JVM com chave AES de `KeyGenerator`, sem Keystore
    - **Property 25: Ida e volta da cifra da API Key**
    - **Validates: Requirements 16.1, 16.10**

  - [x] 8.8 Criar os módulos Hilt `DatabaseModule`, `DataStoreModule` e `SecurityModule`
    - Prover banco, DAOs e DataStores; `@Binds` de `ConversationMemory`, `SettingsRepository` e `ApiKeyStore`
    - _Requirements: 17.3_

- [x] 9. Implementar o motor de voz
  - [x] 9.1 Implementar `MaleVoiceSelector` e `AndroidTtsEngine`
    - Seletor puro: filtra `pt-BR`, identifica voz masculina por `features` ou marcadores de nome configuráveis, prefere vozes sem rede; sem masculina → padrão `pt-BR` + log; sem `pt-BR` → `NoPtBrVoice`
    - `speak` e `stop` com `QUEUE_FLUSH` para barge-in em até 200 ms; estados `Initializing`, `Ready`, `Speaking`, `Error`, `NoPtBrVoice`
    - _Requirements: 4.1, 4.2, 4.3, 4.4, 4.5, 4.9_

  - [x]* 9.2 Escrever testes unitários do `MaleVoiceSelector`
    - Masculina offline preferida, só voz padrão, nenhuma voz `pt-BR`
    - _Requirements: 4.1, 4.2, 4.3_

  - [x] 9.3 Implementar `AndroidSttEngine`
    - `pt-BR`, resultados parciais, `createOnDeviceSpeechRecognizer` (API 31+) ou `EXTRA_PREFER_OFFLINE` no modo local; disponibilidade on-device por API; eventos `Ready`, `Partial`, `Final`, `Error`, `End`; chamadas no main thread
    - _Requirements: 2.1, 2.3, 2.4, 2.5, 2.6, 2.8_

  - [x] 9.4 Implementar `WakePhraseMatcher` e `SpeechWakeWordDetector`
    - Matcher normalizado para "ei guri", "e guri", "hey guri", "fala guri"; laço de reconhecimento com pausa durante a captura de comando; bipe `ToneGenerator` de 150 ms; `stop()` libera o microfone em até 1 s
    - _Requirements: 3.1, 3.2, 3.3, 3.6, 3.8_

  - [x]* 9.5 Escrever testes unitários do `WakePhraseMatcher`
    - Variações com acentos, pontuação e maiúsculas; frases que não devem disparar
    - _Requirements: 3.1_

  - [x] 9.6 Implementar `WakeWordForegroundService`
    - `startForeground` com `FOREGROUND_SERVICE_TYPE_MICROPHONE` (API 30+), notificação persistente com ação "Desativar"; registrar o serviço no manifesto
    - _Requirements: 3.4, 3.6_

  - [x] 9.7 Criar o módulo Hilt `VoiceModule`
    - `@Binds` de `SttEngine`, `TtsEngine` e `WakeWordDetector`
    - _Requirements: 17.3_

- [x] 10. Implementar o cliente Gemini REST com Function Calling
  - [x] 10.1 Criar `GeminiConfig`, os DTOs e a configuração de `Json`
    - `MODEL_ID = "gemini-2.5-flash"`, `BASE_URL`, `CLOUD_TIMEOUT_MS = 5_000`, `THINKING_BUDGET = 0`, `MAX_TOOL_CALLS = 5`
    - DTOs do design com `Json { ignoreUnknownKeys = true; explicitNulls = false }`
    - _Requirements: 5.1, 5.2_

  - [x] 10.2 Implementar `ToolDefinitions` e `ToolCallMapper`
    - As 12 `functionDeclarations` do design; `toAction(name, args)` retorna `null` para nome desconhecido ou tipo errado
    - _Requirements: 5.3, 5.4, 5.8, 8.1_

  - [x] 10.3 Implementar o `HttpClient` Ktor/OkHttp e o mapeamento de erros
    - Só HTTPS (rejeitar `http://` antes do envio), header `x-goog-api-key`
    - Mapear 400 `API_KEY_INVALID`/401/403 → `INVALID_KEY`, 429, 500, 503, outros 5xx → `HTTP_500`, `IOException`/`SocketTimeoutException` → `IO`, erros de TLS e certificado → `SSL`
    - _Requirements: 16.4, 16.5, 5.7, 6.4_

  - [x] 10.4 Implementar `GeminiRestCloudLlmDataSource.generate` e `testConnection`
    - Montar `system_instruction`, `contents` (`USER→user`, `ASSISTANT→model`), `tools` e `toolConfig AUTO`
    - Laço de Function Calling: reenviar o `content` do modelo como `JsonElement` bruto (preserva `thoughtSignature`), executar só nomes conhecidos via `DeviceActionExecutor` com origem `CLOUD`, responder "função não suportada" para desconhecidos, contar chamadas paralelas e retornar `ToolLoopLimitExceeded` na 6ª sem executá-la; texto final concatena partes `text` ignorando `thought`
    - `testConnection` com pedido mínimo e limite de 15 s (sem resposta → `NO_NETWORK`), sem tocar no `ApiKeyStore`
    - _Requirements: 5.3, 5.4, 5.5, 5.8, 5.9, 11.4_

  - [x]* 10.5 Escrever teste de propriedade do laço de Function Calling
    - Ktor `MockEngine` com sequências geradas de chamadas conhecidas e desconhecidas
    - **Property 22: Laço de Function Calling limitado e nomes desconhecidos não executados**
    - **Validates: Requirements 5.4, 5.8, 5.9**

  - [x]* 10.6 Escrever testes unitários do cliente com `MockEngine`
    - Respostas gravadas de texto, `functionCall`, `thoughtSignature` preservado, erros 400/401/403/429/500/503, falha SSL, `testConnection` com cada categoria e timeout de 15 s em tempo virtual
    - _Requirements: 5.5, 5.7, 11.4, 16.4, 16.5_

  - [x] 10.7 Criar o módulo Hilt `CloudModule`
    - Prover `HttpClient` e `@Binds` de `CloudLlmDataSource`
    - _Requirements: 17.3_

- [x] 11. Implementar ações no dispositivo e conectividade
  - [x] 11.1 Implementar `AndroidConnectivityMonitor`
    - `NetworkCallback` com `NET_CAPABILITY_VALIDATED` em `StateFlow`; `currentStatus()` com tipo (WIFI, CELLULAR, NONE) e `validated = false` quando NONE
    - _Requirements: 6.1, 6.2, 8.6_

  - [x] 11.2 Implementar `ConfirmationGatewayImpl`
    - `pending` em `StateFlow`, `requestCallConfirmation` com timeout de 10 s retornando `CONFIRMED`, `DECLINED` ou `TIMEOUT`
    - _Requirements: 16.11, 16.12_

  - [x]* 11.3 Escrever testes unitários do `ConfirmationGatewayImpl` em tempo virtual
    - Confirmação, recusa e 10 s sem resposta
    - _Requirements: 16.11, 16.12_

  - [x] 11.4 Implementar os handlers de apps, bateria, rede, data/hora e configurações
    - `AppLauncherHandler` (launcher + `AppNameMatcher`), `BatteryHandler`, `NetworkHandler`, `DateTimeHandler` (fuso do dispositivo, pt-BR), `SettingsOpenerHandler` (`Settings.Panel.ACTION_WIFI`, `ACTION_BLUETOOTH_SETTINGS` e as 7 telas de configurações com fallback de bateria)
    - Activities iniciadas com `FLAG_ACTIVITY_NEW_TASK` a partir do `ApplicationContext`
    - _Requirements: 8.1, 8.2, 8.3, 8.4, 8.5, 8.6, 8.15, 8.16, 8.21_

  - [x] 11.5 Implementar os handlers de alarme, timer e lanterna
    - `ACTION_SET_ALARM`/`ACTION_SET_TIMER` com extras; sem app de relógio → `NO_CLOCK_APP`
    - `TorchHandler` com `CameraManager.setTorchMode`, `NO_FLASH` e `CAMERA_IN_USE`, sem permissão `CAMERA`
    - _Requirements: 8.7, 8.13, 8.14, 8.20, 14.6_

  - [x] 11.6 Implementar resolução de contatos, ligação e WhatsApp
    - `ContactResolver` com comparação normalizada e até 5 candidatos; `READ_CONTACTS` negada ou contato ausente → falha com motivo e nome
    - `CallHandler`: confirmação via `ConfirmationGateway`, `ACTION_CALL` com `CALL_PHONE`, senão `ACTION_DIAL` e aviso; recusa/timeout → `CALL_CANCELLED`
    - `WhatsAppHandler`: `PhoneNumberNormalizer` + `https://wa.me/<n>` com `setPackage`; não instalado → falha sem navegador
    - _Requirements: 8.8, 8.9, 8.10, 8.11, 8.12, 8.19, 14.7, 14.8, 16.11, 16.12_

  - [x] 11.7 Implementar `AndroidDeviceActionExecutor` e o módulo Hilt `DeviceModule`
    - `DeviceActionValidator.validate` antes do despacho; mesmo resultado para `CLOUD` e `OFFLINE_PARSER`; `supportedTools` = `ToolDefinitions`
    - `@Binds` de `DeviceActionExecutor`, `ConnectivityMonitor` e `ConfirmationGateway`
    - _Requirements: 8.1, 8.17, 8.18_

  - [x]* 11.8 Escrever teste de propriedade de resultado independente da origem
    - Executor com handlers simulados
    - **Property 21: Resultado estruturado válido e independente da origem**
    - **Validates: Requirements 8.17, 8.18**

  - [x]* 11.9 Escrever testes instrumentados com Espresso-Intents
    - Intents de alarme, timer, ligação/discador, WhatsApp, Wi-Fi, Bluetooth e configurações
    - _Requirements: 8.7, 8.8, 8.9, 8.11, 8.15, 8.16_

- [x] 12. Checkpoint - Persistência, voz, nuvem e ações
  - Ensure all tests pass, ask the user if questions arise.

- [x] 13. Implementar o motor local MediaPipe e o gerenciador de modelos
  - [x] 13.1 Implementar `LlmEngine`, `LlmEngineFactory` e `MediaPipeLlmEngine`
    - Adaptador sobre `LlmInference` + `LlmInferenceSession` (sessão nova por pedido), `sizeInTokens`, `close()` fechando sessão e instância; verificar os nomes exatos da API na versão fixada no catálogo
    - _Requirements: 7.1_

  - [x] 13.2 Implementar `MediaPipeLocalLlmDataSource`
    - Carga preguiçosa single-flight com `Mutex` + `CompletableDeferred`, `withTimeout(30_000)` em dispatcher dedicado, captura de `OutOfMemoryError`, `close()` em falha e causa `CORRUPTED`/`INCOMPATIBLE`/`OUT_OF_MEMORY`/`TIMEOUT`; nova tentativa no pedido seguinte
    - `isLoading` em `StateFlow`; prompt em turnos com `ContextWindowBuilder`; `ContextLimitExceeded` sem tocar na memória
    - `onTrimMemory` via `TrimMemoryPolicy`, com descarregamento adiado até o fim da inferência e executado antes de outra; `unload()` para troca e exclusão
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.5, 7.6, 7.7, 7.8, 7.9, 7.10, 7.11, 15.8_

  - [x]* 13.3 Escrever teste de propriedade do mapeamento de `onTrimMemory` e do adiamento
    - `FakeLlmEngine` com inferências intercaladas a `onTrimMemory`
    - **Property 14: Mapeamento de onTrimMemory**
    - **Validates: Requirements 7.4, 7.6**

  - [x]* 13.4 Escrever teste de propriedade da carga única concorrente
    - **Property 15: Carga única para pedidos concorrentes**
    - **Validates: Requirements 7.2, 7.10, 7.8**

  - [x]* 13.5 Escrever testes unitários de falhas de carga
    - Timeout de 30 s em tempo virtual, OOM, arquivo corrompido, recarga após descarregamento
    - _Requirements: 7.5, 7.8, 15.8_

  - [x] 13.6 Implementar `ModelManagerImpl`
    - `precheck` com `ModelImportValidator` e espaço livre; cópia de `ContentResolver` para `models/<uuid>.part` com buffer de 1 MiB, `ensureActive()` por bloco e progresso a cada 1 ponto ou 1 s
    - Renomear, validar com `LlmEngine` em `withTimeout(120_000)` e `close()` em `finally`; falha ou cancelamento apaga o arquivo sem alterar lista nem modelo ativo
    - `setActive` persistente e `delete` chamando `LocalLlmDataSource.unload()` quando necessário
    - _Requirements: 12.2, 12.5, 12.6, 12.7, 12.8, 12.10, 12.11, 12.14_

  - [x]* 13.7 Escrever testes unitários do `ModelManagerImpl`
    - Cancelamento, falha na cópia, validação incompatível e timeout de 120 s, troca e exclusão do modelo ativo
    - _Requirements: 12.6, 12.7, 12.8, 12.10, 12.11_

  - [x] 13.8 Criar o módulo Hilt `LocalModule` e ligar `onTrimMemory` na `GuriApplication`
    - `@Binds` de `LocalLlmDataSource`, `ModelManager` e `LlmEngineFactory`; `GuriApplication.onTrimMemory` chama `localLlm.onTrimMemory(level)`
    - _Requirements: 7.4, 17.3_

- [ ] 14. Implementar o `HybridAssistantRepositoryImpl`
  - [x] 14.1 Implementar `CloudDeadline` com `Clock` injetável
    - Orçamento de 5 s que pausa enquanto o `ConfirmationGateway` aguarda resposta
    - _Requirements: 6.3, 16.12_

  - [-] 14.2 Implementar o roteamento completo em `HybridAssistantRepositoryImpl`
    - `Mutex` por pedido; persistir a mensagem do usuário; offline forçado sem rede; consentimento recusado → rota local sem rede e `PRIVACY_CONSENT_REQUIRED`; chave ausente/corrompida/inválida com os avisos correspondentes; consulta ao `ConnectivityMonitor`; nuvem com `CloudDeadline` e descarte de conteúdo tardio
    - Em Fallback_Trigger: `FallbackPolicy.onFallbackTrigger` e rota local; rota local com `OfflineIntentParser` → executor (uma vez) ou mensagem de parâmetro inválido, senão modelo local; respostas fixas para sem modelo, falha de carga, falha de geração e limite de chamadas de função
    - Prefixar Fallback_Notice com `consumeNotice`, sanitizar, retornar `Empty` sem persistir quando vazio, persistir a resposta com o modo de origem; exatamente uma `AssistantReply` por pedido; nenhuma exceção escapa e `CancellationException` é relançada
    - _Requirements: 1.1, 1.5, 1.8, 5.3, 5.6, 5.7, 5.9, 6.1, 6.2, 6.3, 6.4, 6.5, 6.8, 6.9, 6.10, 6.11, 6.12, 6.13, 6.14, 6.15, 9.1, 9.3, 9.4, 9.8, 9.9, 10.2, 10.5, 16.5, 16.6, 16.8, 16.10_

  - [ ] 14.3 Escrever testes unitários do `HybridAssistantRepositoryImpl` na JVM com fakes
    - Exigido por 17.6: cada causa de fallback, chave ausente e inválida, SSL, consentimento recusado, sem modelo local, falha de geração, limite de chamadas de função, mensagem do usuário mantida na memória
    - _Requirements: 17.4, 17.6, 5.6, 5.7, 6.13, 6.14, 16.5, 16.8_

  - [ ]* 14.4 Escrever teste de propriedade da persona idêntica nos dois cérebros
    - **Property 1: Persona idêntica com sufixo offline apenas acrescentado**
    - **Validates: Requirements 1.1, 1.5**

  - [ ]* 14.5 Escrever teste de propriedade de respostas vazias, com erro ou canceladas
    - **Property 4: Respostas vazias, com erro ou canceladas não são faladas nem persistidas**
    - **Validates: Requirements 1.8, 4.8, 10.2**

  - [ ]* 14.6 Escrever teste de propriedade de uma resposta por pedido e do Fallback_Notice
    - **Property 6: Uma resposta por pedido e Fallback_Notice só no início de cada período de fallback**
    - **Validates: Requirements 6.4, 6.8, 6.9, 6.15**

  - [ ]* 14.7 Escrever teste de propriedade da recuperação para `ONLINE_CLOUD`
    - **Property 7: Recuperação para ONLINE_CLOUD em sucesso da nuvem**
    - **Validates: Requirements 6.10, 6.11**

  - [ ]* 14.8 Escrever teste de propriedade do offline forçado
    - **Property 8: Offline forçado nunca consulta rede nem nuvem**
    - **Validates: Requirements 6.12, 16.6**

  - [ ]* 14.9 Escrever teste de propriedade do fluxo de modo
    - Coletar `assistantMode` com Turbine
    - **Property 9: Fluxo de modo emite só em mudança**
    - **Validates: Requirements 6.6**

  - [ ]* 14.10 Escrever teste de propriedade de sem rede e timeout em tempo virtual
    - **Property 10: Sem rede ou timeout nunca usa resposta da nuvem**
    - **Validates: Requirements 6.1, 6.2, 6.3**

  - [ ]* 14.11 Escrever teste de propriedade do encaminhamento ao modelo local
    - **Property 18: Texto sem intenção vai ao modelo local intacto**
    - **Validates: Requirements 9.3, 9.4, 9.9**

  - [ ]* 14.12 Escrever teste de propriedade do conteúdo do pedido à nuvem
    - **Property 23: Pedido à nuvem contém persona, memória completa e ferramentas**
    - **Validates: Requirements 5.3, 10.5**

  - [ ] 14.13 Criar o módulo Hilt `RepositoryModule`
    - `@Binds` de `HybridAssistantRepository`, `ResponseSanitizer`, `OfflineIntentParser` e `Clock`
    - _Requirements: 17.3_

- [ ] 15. Checkpoint - Motor local e repositório híbrido
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 16. Implementar casos de uso, permissões e ViewModels
  - [ ] 16.1 Implementar os casos de uso do domínio
    - `SendMessageUseCase`, `ClearConversationUseCase`, `ObserveConversationUseCase`, `ObserveAssistantModeUseCase`, `SaveApiKeyUseCase`, `TestApiKeyUseCase`, `RemoveApiKeyUseCase`, `ImportModelUseCase`, `SetActiveModelUseCase`, `DeleteModelUseCase`, `SetForcedOfflineUseCase` (avisa o repositório e dispara a carga sob demanda), `AcceptPrivacyNoticeUseCase`
    - _Requirements: 17.3, 10.9, 11.3, 11.4, 11.7, 12.10, 12.11, 6.12, 7.2, 16.7_

  - [ ] 16.2 Escrever um teste unitário para cada caso de uso
    - Exigido por 17.6
    - _Requirements: 17.6_

  - [ ] 16.3 Implementar `AndroidPermissionManager` e o estado de explicação prévia
    - Activity Result API, uma permissão por pedido, nenhuma na abertura, `POST_NOTIFICATIONS` só em API 33+; explicação de até 200 caracteres com "continuar" e "agora não"; detecção de negação permanente com atalho para as configurações do app; `refresh()` em `ON_START`
    - _Requirements: 14.1, 14.2, 14.3, 14.4, 14.9, 2.9, 3.7_

  - [ ] 16.4 Implementar `AssistantViewModel`
    - Orquestrar STT → `SendMessageUseCase` → TTS; enviar texto aparado uma vez; mensagens de erro de STT (≤ 80 caracteres, ≥ 3 s); microfone desabilitado com foco no texto quando indisponível ou sem permissão; parcial exibido e removido
    - Derivar `voiceState` com `LOADING_MODEL` acima de `PROCESSING`; barge-in por toque, microfone ou wake word (`tts.stop()` e depois `stt.start()`); não falar `Empty`; atalhos e avisos a partir de `ReplyNotice`; confirmação de ligação; aviso de privacidade; integração com wake word e 5 s sem fala
    - Expor só `StateFlow` somente leitura
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.7, 2.8, 2.9, 2.10, 3.2, 3.8, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 5.6, 5.7, 5.9, 6.13, 7.3, 13.5, 13.6, 16.7, 16.8, 16.10, 16.12, 17.5_

  - [ ]* 16.5 Escrever teste de propriedade do envio de texto aparado
    - **Property 5: Texto de entrada aparado é enviado exatamente uma vez**
    - **Validates: Requirements 2.2, 2.7**

  - [ ]* 16.6 Escrever testes unitários do `AssistantViewModel` com Turbine
    - Estados de voz, barge-in, erros de STT, `Empty` sem `speak`, prioridade de `LOADING_MODEL`, confirmação de ligação, aviso de privacidade
    - _Requirements: 2.4, 4.5, 4.6, 4.7, 4.8, 7.3, 16.12_

  - [ ] 16.7 Implementar `ApiKeyViewModel`
    - Validação, salvar com confirmação, revelar só enquanto pressionado, testar conexão com progresso e controles desabilitados, remover com diálogo, link do AI Studio com erro se não abrir, erros de Keystore
    - _Requirements: 11.1, 11.2, 11.3, 11.4, 11.5, 11.6, 11.7, 11.8, 11.9, 11.10, 17.5_

  - [ ]* 16.8 Escrever testes unitários do `ApiKeyViewModel`
    - Rejeição mantém a chave salva, controles desabilitados durante o teste, cancelamento da remoção
    - _Requirements: 11.6, 11.7, 11.10_

  - [ ] 16.9 Implementar `ModelManagementViewModel`
    - Lista com tamanho formatado e data dd/MM/aaaa, total ocupado, pré-verificação e alerta de tamanho, progresso e cancelamento, validação, importação única por vez, ativar, excluir com diálogo, Forced_Offline_Mode, lista vazia
    - _Requirements: 12.1, 12.2, 12.3, 12.4, 12.5, 12.7, 12.8, 12.9, 12.10, 12.11, 12.12, 12.13, 12.14, 12.15, 12.16, 15.3, 17.5_

  - [ ]* 16.10 Escrever testes unitários do `ModelManagementViewModel`
    - Alerta acima de 1,2 GB, botão de importar desabilitado, cancelamento, lista vazia com 0 MB
    - _Requirements: 12.12, 12.15, 12.16, 15.3_

  - [ ] 16.11 Implementar `VoiceSettingsViewModel`
    - Alternar palavra de ativação e escuta em segundo plano com checagem de `RECORD_AUDIO` e `POST_NOTIFICATIONS`; iniciar e parar o `WakeWordForegroundService`
    - _Requirements: 3.4, 3.5, 3.6, 3.7, 14.1, 17.5_

  - [ ]* 16.12 Escrever testes unitários do `VoiceSettingsViewModel`
    - Permissão negada mantém desabilitado; desativação para a escuta
    - _Requirements: 3.6, 3.7_

- [ ] 17. Implementar a interface em Jetpack Compose
  - [ ] 17.1 Implementar `GuriTheme`
    - Material 3 escuro e futurista por padrão quando não houver preferência salva, independente do tema do sistema; cores exclusivas por `AssistantMode`
    - _Requirements: 13.1, 13.4_

  - [ ] 17.2 Implementar os componentes `StateIndicator`, `MessageBubble`, `ConfirmationDialog` e `PermissionRationaleDialog`
    - `StateIndicator` com 5 estados, animação pulsante distinta por estado, rótulo de estado e de modo, `contentDescription` atualizado, animação desligada com redução de animações do sistema e retomada sem reinício
    - _Requirements: 7.3, 13.2, 13.3, 13.4, 13.8, 13.9, 14.2, 16.11_

  - [ ] 17.3 Implementar `AssistantScreen` e `PrivacyNoticeDialog`
    - Lista cronológica com rolagem para a mais recente e estado vazio; transcrição parcial; campo de texto de até 500 caracteres; microfone; toque na tela para barge-in; atalhos (API Key, modelos, instalação de voz, configurações do app); controles para as telas de configuração; mensagens transitórias; diálogo de confirmação de ligação; aviso de privacidade com aceite explícito
    - _Requirements: 2.1, 2.3, 2.5, 2.7, 4.3, 4.5, 13.5, 13.6, 13.7, 13.8, 14.3, 14.4, 16.7, 16.8_

  - [ ] 17.4 Implementar `ApiKeyScreen`
    - Campo de até 256 caracteres, salvar, testar, remover, revelar ao pressionar, progresso, mensagens e link para o AI Studio
    - _Requirements: 11.1, 11.2, 11.3, 11.4, 11.6, 11.7, 11.8, 11.10, 13.8_

  - [ ] 17.5 Implementar `ModelManagementScreen`
    - Seletor `ACTION_OPEN_DOCUMENT`, alerta de tamanho, progresso com cancelar, lista com modelo ativo, total ocupado, exclusão com diálogo, Forced_Offline_Mode, estado vazio
    - _Requirements: 12.1, 12.2, 12.9, 12.11, 12.12, 12.13, 12.15, 12.16, 15.3, 13.8_

  - [ ] 17.6 Implementar `VoiceSettingsScreen`
    - Alternadores de palavra de ativação e escuta em segundo plano, com explicação de permissão
    - _Requirements: 3.5, 3.7, 13.7, 13.8_

  - [ ] 17.7 Implementar `GuriNavHost`, ligar a `MainActivity` e o observador de ciclo de vida
    - Navegação a partir da `AssistantScreen` em até 2 toques, voltar preservando as mensagens; `ProcessLifecycleOwner` chama `PermissionManager.refresh()` e retoma ou para o `WakeWordDetector` em primeiro e segundo plano
    - _Requirements: 13.7, 14.9, 3.1, 3.4_

  - [ ]* 17.8 Escrever testes de UI Compose
    - Rótulos e `contentDescription` do `StateIndicator`, redução de animações, estado vazio, navegação de volta, tema escuro padrão
    - _Requirements: 13.1, 13.2, 13.6, 13.7, 13.8, 13.9_

- [ ] 18. Verificações de integração e arquitetura
  - [ ]* 18.1 Escrever testes de arquitetura com Konsist
    - `domain` sem imports de `android.*`, `androidx.*`, `data` ou `presentation`; nenhum `MutableStateFlow` público fora de ViewModels; pacote base `br.com.ademar.guri`
    - _Requirements: 17.1, 17.2, 17.5_

  - [ ]* 18.2 Escrever testes instrumentados de adaptadores Android
    - Keystore real (cifra e decifra), Room em dispositivo, regras de backup, manifesto sem `CAMERA`, `AndroidSttEngine`, `AndroidTtsEngine`, `WakeWordForegroundService`
    - _Requirements: 14.5, 14.6, 16.1, 16.3, 3.4_

  - [ ]* 18.3 Escrever benchmarks de desempenho
    - Microbenchmark do parser (≤ 50 ms em 95% de 1.000 execuções); macrobenchmark de carga do modelo, primeiro token, início da fala na nuvem e JankStats para quadros acima de 700 ms
    - _Requirements: 9.7, 15.1, 15.5, 15.6, 15.7, 15.10_

- [ ] 19. Checkpoint final - Executar `./gradlew testDebugUnitTest`
  - Ensure all tests pass, ask the user if questions arise.

## Notes

- Tarefas marcadas com `*` são opcionais e podem ser puladas para um MVP mais rápido.
- As tarefas 14.3 e 16.2 não são opcionais porque o requisito 17.6 exige ao menos um teste unitário por caso de uso e para o `HybridAssistantRepository`.
- Cada tarefa referencia requisitos específicos para rastreabilidade; os testes de propriedade citam o número da propriedade do design.
- Os testes de propriedade usam Kotest Property com no mínimo 100 iterações; testes de tempo (5 s, 10 s, 30 s, 120 s) usam tempo virtual do `kotlinx-coroutines-test`.
- Os benchmarks da tarefa 18.3 precisam do Galaxy S20 FE para produzir números válidos.
- Os nomes exatos dos métodos da MediaPipe LLM Inference API devem ser conferidos na versão fixada no `libs.versions.toml` (tarefa 13.1).

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["1.2", "1.3", "2.1"] },
    { "id": 2, "tasks": ["2.2", "3.1", "3.4", "4.1", "5.1", "5.3", "5.5", "5.7", "5.9", "6.1", "6.3"] },
    { "id": 3, "tasks": ["2.3", "4.2", "8.1", "8.5", "8.6", "9.1", "9.3", "9.4", "10.1", "11.1", "11.2", "13.1"] },
    { "id": 4, "tasks": ["3.2", "3.3", "3.5", "4.3", "4.4", "5.2", "5.4", "5.6", "5.8", "5.10", "5.11", "6.2", "6.4", "8.2", "8.7", "9.2", "9.5", "9.6", "10.2", "11.3", "11.4", "13.2", "13.6"] },
    { "id": 5, "tasks": ["8.3", "8.4", "8.8", "9.7", "10.3", "11.5", "13.3", "13.4", "13.5", "13.7"] },
    { "id": 6, "tasks": ["10.4", "11.6"] },
    { "id": 7, "tasks": ["10.5", "10.6", "10.7", "11.7"] },
    { "id": 8, "tasks": ["11.8", "11.9", "13.8", "14.1"] },
    { "id": 9, "tasks": ["14.2"] },
    { "id": 10, "tasks": ["14.3", "14.4", "14.5", "14.6", "14.7", "14.8", "14.9", "14.10", "14.11", "14.12", "14.13", "16.1", "16.3"] },
    { "id": 11, "tasks": ["16.2", "16.4", "16.7", "16.9", "16.11"] },
    { "id": 12, "tasks": ["16.5", "16.6", "16.8", "16.10", "16.12", "17.1"] },
    { "id": 13, "tasks": ["17.2"] },
    { "id": 14, "tasks": ["17.3", "17.4", "17.5", "17.6"] },
    { "id": 15, "tasks": ["17.7"] },
    { "id": 16, "tasks": ["17.8", "18.1", "18.2", "18.3"] }
  ]
}
```
