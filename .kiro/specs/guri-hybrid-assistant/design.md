# Design Document

## Overview

O G.U.R.I. é um assistente de voz Android nativo (Kotlin 2.x, Jetpack Compose/Material 3, Clean Architecture + MVVM, Hilt) com dois "cérebros":

- **Primário (nuvem):** `gemini-2.5-flash` via API REST v1beta do Gemini (`generateContent`), com Function Calling para executar ações no dispositivo.
- **Secundário (local):** modelo INT4 executado pela MediaPipe LLM Inference API (`com.google.mediapipe:tasks-genai`), usado como fallback automático, em modo offline forçado e sem rede.

Entrada e saída de voz usam `SpeechRecognizer` e `TextToSpeech` em `pt-BR`. O `HybridAssistantRepository` concentra a decisão de roteamento: consulta o Forced_Offline_Mode, o consentimento de privacidade, a presença da API Key e a conectividade validada, chama a nuvem com tempo limite de 5 s e, em qualquer Fallback_Trigger, reenvia o mesmo pedido ao caminho local (Offline_Intent_Parser primeiro, modelo local depois). Ele emite o `AssistantMode` como `Flow` e garante exatamente uma resposta por pedido.

A lógica que varia com a entrada (sanitização de Markdown, parser de intenções, normalização de horários, janela de contexto, política de fallback, memória de 10 mensagens, validações de API Key e de importação de modelo, normalização de número de WhatsApp, correspondência de nomes de apps) fica em Kotlin puro na camada de domínio, testável na JVM com testes de propriedade.

### Decisões técnicas e justificativas

| Decisão | Escolha | Justificativa | Alternativas descartadas |
|---|---|---|---|
| Cliente da nuvem | API REST v1beta `generateContent` via Ktor Client (engine OkHttp) + kotlinx.serialization | O SDK `com.google.ai.client.generativeai` está descontinuado. A REST dá controle total sobre timeout, códigos HTTP (429/500/503/400/401/403), `functionCall`/`functionResponse` e repasse das partes do modelo com thought signatures. | SDK legado (descontinuado); Firebase AI Logic (exige projeto Firebase e `google-services.json`, contraria o modelo "usuário traz a própria chave"). |
| Id do modelo da nuvem | Constante única `GeminiConfig.MODEL_ID = "gemini-2.5-flash"` | O Google informou que, a partir de 1º/12/2026, pedidos de uso geral a Gemini 2.5 Flash/Pro na Gemini Developer API podem ser roteados para modelos mais novos ([Firebase AI Logic, Function calling](https://firebase.google.com/docs/ai-logic/function-calling?api=dev)). Uma constante única facilita a troca. | Id espalhado no código. |
| Raciocínio da nuvem | `generationConfig.thinkingConfig.thinkingBudget = 0` (constante configurável) | Reduz a latência para caber no Cloud_Timeout de 5 s e na meta de 3 s até o início da fala (15.5). | Thinking dinâmico (latência imprevisível). |
| Motor local | MediaPipe `LlmInference` + `LlmInferenceSession`, isolado atrás do adaptador `LlmEngine` | Exigido pelos requisitos. A documentação do Google marca a LLM Inference API como em manutenção e recomenda LiteRT-LM ([MediaPipe LLM Inference](https://developers.google.com/edge/mediapipe/solutions/genai/llm_inference)). O adaptador permite migrar sem tocar no domínio. Versão fixada em `libs.versions.toml`; nomes exatos de métodos são verificados na implementação. | Uso direto de `LlmInference` no repositório. |
| DI | Hilt | Integração com ViewModel e Service; grafo validado em compilação. Registrado conforme 17.3. | Koin (erros só em runtime). |
| Memória da conversa | Room (tabela `messages`), inserção + corte para 10 em `@Transaction` | Atomicidade entre inserir e cortar; ordenação por `timestampMillis, id`; `Flow` reativo para a UI. | DataStore (sem transação por item). |
| Configurações | DataStore Preferences | Chaves simples: offline forçado, palavra de ativação, escuta em segundo plano, consentimento, id do modelo ativo, tema. | SharedPreferences (API síncrona). |
| Metadados de modelos | Tabela Room `local_models` | Lista com nome, tamanho e data, exposta como `Flow`. | JSON no DataStore. |
| API Key | AES-256-GCM (`AES/GCM/NoPadding`, tag 128 bits) com chave do Android Keystore; IV + ciphertext em Base64 no DataStore | Atende 16.1 sem `androidx.security:security-crypto` (descontinuada). | EncryptedSharedPreferences. |
| Backup | `android:allowBackup="false"` + `backup_rules.xml` (Android 10–11) e `data_extraction_rules.xml` (12+) excluindo banco, DataStore e modelos | Atende 16.3. | — |
| Palavra de ativação | Laço contínuo de `SpeechRecognizer` com correspondência normalizada de "ei guri"/"fala guri"; só em primeiro plano por padrão; serviço com `foregroundServiceType="microphone"` opcional | Sem custo e sem dependência externa. Porcupine/Vosk ficam como alternativas futuras atrás de `WakeWordDetector`. | Porcupine (chave e licença), Vosk (modelo extra). |
| Testes | JUnit 5 + kotlinx-coroutines-test (tempo virtual) + Kotest Property + Turbine + fakes/MockK | O tempo virtual testa o timeout de 5 s sem espera real; Kotest Property é a biblioteca PBT madura para Kotlin/JVM. | PBT feito à mão. |
| SDK | `minSdk = 29`; `targetSdk` = versão exigida pelo Google Play na data de início (35 ou 36); Kotlin 2.x com plugin do compilador Compose | 15.11 e 17.1. | — |

## Architecture

### Camadas e dependências

```mermaid
flowchart LR
    subgraph presentation["presentation (Compose + ViewModels)"]
        AVM[AssistantViewModel]
        AKVM[ApiKeyViewModel]
        MMVM[ModelManagementViewModel]
        VSVM[VoiceSettingsViewModel]
    end
    subgraph voice["voice (adaptadores Android)"]
        STT[AndroidSttEngine]
        TTS[AndroidTtsEngine]
        WW[SpeechWakeWordDetector]
        SVC[WakeWordForegroundService]
    end
    subgraph domain["domain (Kotlin puro)"]
        UC[use cases]
        RI[interfaces de repositório e fontes]
        LOGIC["logic: ResponseSanitizer, OfflineIntentParser, PersonaPrompt, ContextWindowBuilder, FallbackPolicy, validators"]
    end
    subgraph data["data"]
        HAR[HybridAssistantRepositoryImpl]
        CLOUD[GeminiRestCloudLlmDataSource]
        LOCAL[MediaPipeLocalLlmDataSource]
        MEM[RoomConversationMemory]
        SET[DataStoreSettingsRepository]
        KEY[KeystoreApiKeyStore]
        DEV[AndroidDeviceActionExecutor]
        CON[AndroidConnectivityMonitor]
        MM[ModelManagerImpl]
    end
    DI[di: módulos Hilt]
    presentation --> domain
    voice --> domain
    data --> domain
    DI --> presentation
    DI --> data
    DI --> voice
```

Regras (17.2): `domain` tem zero imports de `android.*`, `androidx.*`, `presentation` ou `data`. `presentation` e `data` dependem só de `domain`; apenas `di` conhece as implementações concretas. `voice` segue as mesmas regras de `data` (adaptador de infraestrutura). A regra é verificada por teste de arquitetura com Konsist e reforçada colocando `domain` em módulo Gradle JVM puro (`:domain`, plugin `kotlin("jvm")`).

### Diagrama de componentes

```mermaid
flowchart TB
    UI[AssistantScreen + StateIndicator] -->|eventos| AVM[AssistantViewModel]
    AVM -->|StateFlow AssistantUiState| UI
    AVM --> STT[SttEngine]
    AVM --> TTS[TtsEngine]
    AVM --> WW[WakeWordDetector]
    AVM --> PM[PermissionManager]
    AVM --> CG[ConfirmationGateway]
    AVM --> SEND[SendMessageUseCase]
    SEND --> HAR[HybridAssistantRepository]
    HAR --> SETR[SettingsRepository]
    HAR --> AKS[ApiKeyStore]
    HAR --> CMON[ConnectivityMonitor]
    HAR --> CLOUD[CloudLlmDataSource]
    HAR --> PARSER[OfflineIntentParser]
    HAR --> LOCAL[LocalLlmDataSource]
    HAR --> MEM[ConversationMemory]
    HAR --> SAN[ResponseSanitizer]
    CLOUD --> DAE[DeviceActionExecutor]
    HAR --> DAE
    DAE --> CG
    LOCAL --> ENG[LlmEngine / MediaPipe]
    LOCAL --> MM[ModelManager]
    MM --> ENG
    APP[GuriApplication ComponentCallbacks2] -->|onTrimMemory| LOCAL
    CLOUD --> HTTP[(Gemini REST HTTPS)]
    MEM --> ROOM[(Room)]
    SETR --> DS[(DataStore)]
    AKS --> KS[(Android Keystore + DataStore)]
```

### Fluxo de roteamento do HybridAssistantRepository

```mermaid
flowchart TD
    START([Pedido do usuário: texto aparado]) --> PERSIST_U[Persistir mensagem do usuário na Conversation_Memory]
    PERSIST_U --> FORCED{Forced_Offline_Mode ativo?}
    FORCED -- sim --> SET_OFF_F[mode = OFFLINE_EDGE<br/>periodo iniciado por fallback = false<br/>sem consultar conectividade nem nuvem]
    SET_OFF_F --> LOCALPATH
    FORCED -- não --> CONSENT{Consentimento de privacidade aceito?}
    CONSENT -- não --> FT_CONSENT[Rota local sem rede<br/>UI: reexibir aviso de privacidade]
    FT_CONSENT --> FB
    CONSENT -- sim --> KEYQ{API Key presente e decifrável?}
    KEYQ -- não --> FT_KEY[Fallback_Trigger: chave ausente<br/>UI: atalho para Api_Key_Screen<br/>chave corrompida: apagar e avisar]
    FT_KEY --> FB
    KEYQ -- sim --> NET{Connectivity_Monitor:<br/>NET_CAPABILITY_VALIDATED?}
    NET -- não --> FT_NET[Fallback_Trigger: sem rede]
    FT_NET --> FB
    NET -- sim --> CLOUDCALL["withTimeout(5000) { cloud.generate(...) }<br/>inclui laço de Function Calling"]
    CLOUDCALL --> RES{Resultado}
    RES -- sucesso completo --> RECOVER[Se mode == OFFLINE_EDGE:<br/>mode = ONLINE_CLOUD antes de entregar<br/>periodo de fallback encerrado]
    RECOVER --> DELIVER_C[Entregar resposta sem Fallback_Notice]
    RES -- "TimeoutCancellation (5 s)" --> FT_TO[Fallback_Trigger: timeout<br/>cancelar e descartar resposta tardia]
    RES -- "SocketTimeoutException / IOException<br/>(inclui SSLHandshake / certificado)" --> FT_IO[Fallback_Trigger: IO<br/>SSL: UI aviso de conexão segura]
    RES -- "HTTP 429 / 500 / 503" --> FT_HTTP[Fallback_Trigger: HTTP]
    RES -- "HTTP 400 / 401 / 403 chave inválida" --> FT_INV[Fallback sem nova tentativa<br/>UI: aviso de chave inválida + atalho]
    RES -- "limite de 5 chamadas de função" --> LOOPFAIL[Resposta fixa: ação não pôde ser concluída]
    FT_TO --> FB
    FT_IO --> FB
    FT_HTTP --> FB
    FT_INV --> FB
    FB[Descartar conteúdo parcial da nuvem<br/>se mode == ONLINE_CLOUD: mode = OFFLINE_EDGE e<br/>periodo iniciado por fallback = true, noticePending = true<br/>iniciar rota local em até 100 ms] --> LOCALPATH
    LOCALPATH[Rota local] --> PARSE{OfflineIntentParser identifica Device_Action?}
    PARSE -- "sim, parâmetros válidos" --> EXEC[DeviceActionExecutor.execute uma vez<br/>compor resposta pelo resultado]
    PARSE -- "sim, parâmetro ausente/inválido" --> PARAMMSG[Resposta: qual parâmetro falta ou é inválido]
    PARSE -- não --> AVAIL{Local_Model_File ativo e carregável?}
    AVAIL -- não --> FIXED_NA[Resposta fixa: sem conexão e sem modelo local<br/>UI: atalho Model_Management_Screen]
    AVAIL -- sim --> GEN[LocalLlmDataSource.generate<br/>Persona + sufixo offline + janela de contexto]
    GEN -- falha na geração --> FIXED_ERR[Resposta fixa: não consegui responder]
    GEN -- sucesso --> NOTICEQ
    EXEC --> NOTICEQ
    PARAMMSG --> NOTICEQ
    FIXED_NA --> NOTICEQ
    FIXED_ERR --> NOTICEQ
    NOTICEQ{noticePending?}
    NOTICEQ -- sim --> PREFIX[Prefixar Fallback_Notice<br/>noticePending = false]
    NOTICEQ -- não --> DELIVER_L
    PREFIX --> DELIVER_L[Entregar resposta]
    DELIVER_C --> SANIT
    DELIVER_L --> SANIT
    LOOPFAIL --> SANIT
    SANIT[ResponseSanitizer] --> EMPTY{Texto vazio?}
    EMPTY -- sim --> EMPTYR[AssistantReply.Empty<br/>não persiste, não fala]
    EMPTY -- não --> PERSIST_A[Persistir resposta do assistente<br/>com Assistant_Mode de origem]
    PERSIST_A --> OUT([Exatamente uma AssistantReply por pedido])
    EMPTYR --> OUT
```

Notas sobre o fluxo:

- **Consentimento recusado (16.8):** o pedido segue pela rota local sem nenhum envio à rede. O Fallback_Notice não se aplica, porque o modo nunca esteve `ONLINE_CLOUD` nesse caso. O mesmo vale para a ausência de chave quando o modo já é `OFFLINE_EDGE`.
- **Fallback_Notice (6.8, 6.9, 6.15):** `noticePending` só vira `true` na transição `ONLINE_CLOUD → OFFLINE_EDGE` causada por Fallback_Trigger, e volta a `false` depois de prefixar a primeira resposta. Novos Fallback_Triggers dentro do mesmo período offline não religam o aviso. A transição para `ONLINE_CLOUD` (6.11) encerra o período. O estado inicial do app é `ONLINE_CLOUD` (ou `OFFLINE_EDGE` se o offline forçado estiver ativo na inicialização).
- **Forced_Offline_Mode (6.12):** sem consulta ao `ConnectivityMonitor`, sem chamada à nuvem e sem Fallback_Notice; ao ativar, `noticePending = false`.
- **Exclusão mútua:** pedidos são serializados por um `Mutex` no repositório; o ViewModel desabilita o envio enquanto o estado é PROCESSING/LOADING_MODEL.

### Sequência do laço de Function Calling

```mermaid
sequenceDiagram
    autonumber
    participant H as HybridAssistantRepositoryImpl
    participant C as GeminiRestCloudLlmDataSource
    participant G as Gemini API (HTTPS)
    participant D as DeviceActionExecutor
    participant CG as ConfirmationGateway
    H->>C: generate(persona, history, toolDefs) dentro de withTimeout(5000)
    C->>G: POST :generateContent (system_instruction, contents, tools, toolConfig AUTO)
    loop enquanto a resposta contiver functionCall e callCount < 5
        G-->>C: candidates[0].content.parts[functionCall{name,args}]
        C->>C: anexar content do modelo sem alteração (thought signatures)
        alt name em ToolDefinitions
            C->>D: execute(ToolCallMapper.toAction(name,args), origin=CLOUD)
            opt make_call
                D->>CG: requestCallConfirmation(alvo) (10 s)
                CG-->>D: CONFIRMED / DECLINED / TIMEOUT
            end
            D-->>C: DeviceActionResult(success, description)
        else nome desconhecido
            C->>C: não aciona o executor
            C->>C: result = {success:false, description:"função não suportada"}
        end
        C->>C: callCount++
        C->>G: POST com parte functionResponse{name, response}
    end
    alt resposta de texto
        G-->>C: parts[text]
        C-->>H: CloudResult.Success(text)
    else 6ª chamada de função recebida
        C-->>H: CloudResult.ToolLoopLimitExceeded (6ª não executada)
    end
```

**Decisão sobre o Cloud_Timeout e a confirmação de ligação:** a confirmação de ligação pode levar até 10 s (16.12), mais que o Cloud_Timeout de 5 s (6.3). Para que a espera pelo usuário não gere fallback, o orçamento de 5 s é controlado por um `CloudDeadline` (relógio injetável) que conta só o tempo de rede e de processamento e fica pausado enquanto o `ConfirmationGateway` aguarda resposta. O repositório usa `withTimeout` sobre o tempo restante do `CloudDeadline` a cada etapa do laço. Essa interpretação de 6.3 pode ser revista com o usuário.

### Fluxo de confirmação de ligação

```mermaid
sequenceDiagram
    participant D as DeviceActionExecutor
    participant CG as ConfirmationGateway
    participant VM as AssistantViewModel
    participant U as Usuário
    D->>CG: requestCallConfirmation(CallTarget(nome, número))
    CG-->>VM: pendingConfirmation (StateFlow)
    VM->>U: diálogo + TTS "Ligo pra Fulano?"
    alt toque/fala "sim" em até 10 s
        U->>VM: confirmar
        VM->>CG: respond(CONFIRMED)
        CG-->>D: CONFIRMED → ACTION_CALL
    else "não" ou 10 s sem resposta
        CG-->>D: DECLINED/TIMEOUT
        D-->>D: DeviceActionResult.Failure("ligação cancelada")
    end
```

### Ciclo de vida do modelo local

```mermaid
stateDiagram-v2
    [*] --> Unloaded
    Unloaded --> Loading: primeiro pedido local / Forced_Offline ativado
    Loading --> Ready: carga OK (< 30 s)
    Loading --> Unloaded: falha / OOM / 30 s (libera recursos, erro com causa)
    Ready --> Inferring: generate()
    Inferring --> Ready: fim ou cancelamento
    Inferring --> UnloadPending: onTrimMemory(10, 15, >=20)
    UnloadPending --> Unloaded: fim da inferência → close()
    Ready --> Unloaded: onTrimMemory(10, 15, >=20) / troca ou exclusão do modelo ativo
```

- **Carga preguiçosa e single-flight:** um `Mutex` protege a instância. O primeiro chamador cria um `Deferred<LlmEngine>` (`CompletableDeferred`) e chamadores concorrentes aguardam o mesmo `Deferred`, em ordem de chegada (7.10). Nenhuma carga na inicialização do app (7.2).
- **Timeout de carga:** `withTimeout(30_000)` em `Dispatchers.Default`/dispatcher dedicado de thread única; falha chama `close()` na instância parcial, zera referências e retorna `LocalError.LoadFailed(cause)` com `cause ∈ {CORRUPTED, INCOMPATIBLE, OUT_OF_MEMORY, TIMEOUT}` (7.8, 15.8). `OutOfMemoryError` é capturado especificamente.
- **Descarregamento adiado:** se `onTrimMemory` chegar durante inferência, marca `unloadPending = true`; ao final da inferência, o descarregamento ocorre dentro do mesmo `Mutex`, antes de qualquer nova inferência (7.6).
- **Mapeamento de `onTrimMemory`:** `TrimMemoryPolicy.shouldUnload(level) = level == 10 || level == 15 || level >= 20` (7.4). Níveis 5 (`RUNNING_MODERATE`) e outros abaixo de 10 não descarregam.
- **Troca/exclusão do modelo ativo:** `ModelManager` chama `LocalLlmDataSource.unload()` (12.10, 12.11).

## Components and Interfaces

### Estrutura de pacotes

```
br.com.ademar.guri
├── GuriApplication.kt                 // @HiltAndroidApp, ComponentCallbacks2 → TrimMemoryDispatcher
├── core
│   ├── coroutines/DispatcherProvider.kt   // io, default, main, localInference
│   ├── result/Outcome.kt
│   ├── text/TextNormalizer.kt          // remoção de acentos, lowercase, trim (Kotlin puro)
│   └── log/SafeLogger.kt               // logs sem dados sensíveis em release (16.2)
├── domain
│   ├── model/        // AssistantMode, ChatMessage, Role, AssistantReply, DeviceAction, DeviceActionResult,
│   │                 // LocalModelInfo, VoiceState, CloudResult, LocalResult, SettingsSnapshot, ...
│   ├── repository/   // HybridAssistantRepository, CloudLlmDataSource, LocalLlmDataSource,
│   │                 // ConnectivityMonitor, ConversationMemory, ApiKeyStore, ModelManager,
│   │                 // DeviceActionExecutor, SettingsRepository, ConfirmationGateway, Clock
│   ├── usecase/      // SendMessageUseCase, ClearConversationUseCase, ObserveConversationUseCase,
│   │                 // ObserveAssistantModeUseCase, SaveApiKeyUseCase, TestApiKeyUseCase,
│   │                 // RemoveApiKeyUseCase, ImportModelUseCase, SetActiveModelUseCase,
│   │                 // DeleteModelUseCase, SetForcedOfflineUseCase, AcceptPrivacyNoticeUseCase
│   └── logic/
│       ├── ResponseSanitizer.kt
│       ├── OfflineIntentParser.kt + PtBrTimeParser.kt
│       ├── PersonaPrompt.kt
│       ├── ContextWindowBuilder.kt
│       ├── FallbackPolicy.kt           // máquina de estados de modo e Fallback_Notice
│       ├── TrimMemoryPolicy.kt
│       ├── AppNameMatcher.kt
│       ├── PhoneNumberNormalizer.kt
│       ├── ApiKeyValidator.kt + ApiKeyMasker.kt
│       ├── ModelImportValidator.kt + SizeFormatter.kt
│       └── DeviceActionValidator.kt
├── data
│   ├── cloud/gemini/   // GeminiRestCloudLlmDataSource, GeminiApi (Ktor), dto/*, ToolDefinitions, ToolCallMapper, GeminiConfig
│   ├── local/mediapipe/ // MediaPipeLocalLlmDataSource, LlmEngine, MediaPipeLlmEngine, TokenCounter
│   ├── memory/room/    // GuriDatabase, MessageEntity, MessageDao, RoomConversationMemory
│   ├── settings/datastore/ // DataStoreSettingsRepository
│   ├── security/keystore/  // KeystoreApiKeyStore, AesGcmCipher
│   ├── device/actions/ // AndroidDeviceActionExecutor, handlers/* (AppLauncher, Battery, Network, Alarm, Call, WhatsApp, Torch, SettingsOpener)
│   ├── connectivity/   // AndroidConnectivityMonitor
│   ├── model/manager/  // ModelManagerImpl, LocalModelEntity, LocalModelDao, StorageInfo
│   └── repository/     // HybridAssistantRepositoryImpl
├── voice
│   ├── stt/        // AndroidSttEngine
│   ├── tts/        // AndroidTtsEngine, MaleVoiceSelector
│   ├── wakeword/   // SpeechWakeWordDetector, WakePhraseMatcher
│   └── service/    // WakeWordForegroundService (foregroundServiceType=microphone)
├── presentation
│   ├── assistant/        // AssistantScreen, AssistantViewModel, AssistantUiState
│   ├── settings/apikey/  // ApiKeyScreen, ApiKeyViewModel, ApiKeyUiState
│   ├── settings/model/   // ModelManagementScreen, ModelManagementViewModel, ModelManagementUiState
│   ├── settings/voice/   // VoiceSettingsScreen, VoiceSettingsViewModel
│   ├── privacy/          // PrivacyNoticeDialog
│   ├── permissions/      // AndroidPermissionManager, PermissionRationaleDialog
│   ├── components/       // StateIndicator, MessageBubble, ConfirmationDialog
│   ├── navigation/       // GuriNavHost
│   └── theme/            // GuriTheme (escuro por padrão)
└── di
    ├── AppModule.kt, CloudModule.kt, LocalModule.kt, DatabaseModule.kt,
    ├── DataStoreModule.kt, DeviceModule.kt, VoiceModule.kt, RepositoryModule.kt (@Binds)
```

`PermissionManager` e `ConfirmationGateway` têm interface no domínio quando usados por componentes de dados; a implementação de `PermissionManager` usa a Activity Result API e fica em `presentation/permissions`.

### Domínio: repositório híbrido

```kotlin
package br.com.ademar.guri.domain.repository

interface HybridAssistantRepository {
    /** Fluxo do modo ativo; emite somente em mudança (distinctUntilChanged). */
    val assistantMode: Flow<AssistantMode>
    /** Estado de carga do modelo local, usado pelo State_Indicator (7.3). */
    val localModelLoading: Flow<Boolean>
    /** Processa um pedido e retorna exatamente uma resposta (6.15). */
    suspend fun send(userText: String): AssistantReply
    suspend fun onForcedOfflineChanged(enabled: Boolean)
}
```

```kotlin
package br.com.ademar.guri.data.repository

class HybridAssistantRepositoryImpl @Inject constructor(
    private val cloud: CloudLlmDataSource,
    private val local: LocalLlmDataSource,
    private val connectivity: ConnectivityMonitor,
    private val memory: ConversationMemory,
    private val settings: SettingsRepository,
    private val apiKeyStore: ApiKeyStore,
    private val intentParser: OfflineIntentParser,
    private val executor: DeviceActionExecutor,
    private val sanitizer: ResponseSanitizer,
    private val persona: PersonaPrompt,
    private val clock: Clock,
    private val cloudTimeoutMillis: Long = GeminiConfig.CLOUD_TIMEOUT_MS, // 5_000
) : HybridAssistantRepository {
    private val policy = FallbackPolicy(initial = AssistantMode.ONLINE_CLOUD)
    private val mutex = Mutex()
    override val assistantMode: Flow<AssistantMode> = policy.mode // StateFlow → só muda em mudança
    override suspend fun send(userText: String): AssistantReply = mutex.withLock { /* fluxo acima */ }
    private suspend fun tryCloud(history: List<ChatMessage>, apiKey: String): CloudResult
    private suspend fun runLocalPath(userText: String, history: List<ChatMessage>): RawReply
}
```

`CloudLlmDataSource`, `LocalLlmDataSource`, `ConnectivityMonitor` e `ConversationMemory` são interfaces do domínio, permitindo instanciar o repositório na JVM com fakes (17.4).

```kotlin
package br.com.ademar.guri.domain.logic

/** Máquina de estados pura para modo e Fallback_Notice (6.6, 6.8, 6.9, 6.11, 6.12, 6.15). */
class FallbackPolicy(initial: AssistantMode) {
    val mode: StateFlow<AssistantMode>
    fun onForcedOffline(enabled: Boolean)
    fun onCloudSuccess()                     // OFFLINE_EDGE → ONLINE_CLOUD; encerra período
    fun onFallbackTrigger(cause: FallbackCause) // ONLINE_CLOUD → OFFLINE_EDGE; noticePending = true
    fun onLocalWithoutCloudAttempt()          // consentimento recusado: OFFLINE_EDGE sem notice
    fun consumeNotice(): Boolean              // true só uma vez por período iniciado por fallback
}

enum class FallbackCause { NO_NETWORK, MISSING_KEY, INVALID_KEY, TIMEOUT, IO, SSL, HTTP_429, HTTP_500, HTTP_503 }
```

### Domínio: fontes de dados de LLM

```kotlin
interface CloudLlmDataSource {
    /**
     * Executa o pedido completo, incluindo o laço de Function Calling (máx. 5 chamadas).
     * Lança CancellationException quando cancelado pelo timeout do repositório.
     */
    suspend fun generate(request: CloudRequest): CloudResult
    /** Pedido mínimo para "testar conexão" (11.4); não altera o ApiKeyStore. */
    suspend fun testConnection(apiKey: String): ConnectionTestResult
}

data class CloudRequest(
    val apiKey: String,
    val systemInstruction: String,          // Persona_Prompt
    val history: List<ChatMessage>,         // toda a Conversation_Memory, cronológica (inclui pedido atual)
    val tools: List<ToolDefinition>,        // uma por Device_Action
)

sealed interface CloudResult {
    data class Success(val text: String) : CloudResult
    data class Failure(val cause: FallbackCause) : CloudResult
    data object ToolLoopLimitExceeded : CloudResult
}

enum class ConnectionTestResult { SUCCESS, INVALID_KEY, RATE_LIMITED, NO_NETWORK, SERVER_ERROR }

interface LocalLlmDataSource {
    val isLoading: StateFlow<Boolean>
    suspend fun isAvailable(): Boolean                    // há modelo ativo registrado
    suspend fun ensureLoaded(): LocalResult<Unit>         // single-flight, 30 s
    suspend fun generate(request: LocalRequest): LocalResult<String>
    suspend fun unload()                                  // troca/exclusão de modelo
    fun onTrimMemory(level: Int)                          // aplica TrimMemoryPolicy, adia se inferindo
}

data class LocalRequest(val systemInstruction: String, val history: List<ChatMessage>, val userMessage: String)

sealed interface LocalResult<out T> {
    data class Ok<T>(val value: T) : LocalResult<T>
    data class Err(val error: LocalError) : LocalResult<Nothing>
}
sealed interface LocalError {
    data object NoActiveModel : LocalError
    data class LoadFailed(val cause: LoadFailureCause) : LocalError
    data object ContextLimitExceeded : LocalError
    data class GenerationFailed(val message: String) : LocalError
}
enum class LoadFailureCause { CORRUPTED, INCOMPATIBLE, OUT_OF_MEMORY, TIMEOUT }
```

Adaptador do MediaPipe (camada de dados):

```kotlin
interface LlmEngine : AutoCloseable {
    fun sizeInTokens(text: String): Int
    suspend fun generate(prompt: String): String     // sessão nova por pedido
}

class MediaPipeLlmEngine(context: Context, modelPath: String, maxTokens: Int) : LlmEngine {
    // LlmInference.createFromOptions(context, LlmInferenceOptions.builder()
    //     .setModelPath(modelPath).setMaxTokens(maxTokens).build())
    // LlmInferenceSession.createFromOptions(...).addQueryChunk(prompt); generateResponseAsync()
    // close() fecha sessão e LlmInference
}

class MediaPipeLocalLlmDataSource @Inject constructor(
    private val engineFactory: LlmEngineFactory,
    private val modelManager: ModelManager,
    private val contextBuilder: ContextWindowBuilder,
    private val dispatchers: DispatcherProvider,
    private val loadTimeoutMillis: Long = 30_000,
) : LocalLlmDataSource
```

O prompt local é montado em formato de turnos simples (`<persona>\n\nUsuário: ...\nGuri: ...`), usando o template de chat do modelo quando conhecido. `ContextWindowBuilder` decide quais mensagens entram.

```kotlin
class ContextWindowBuilder(private val tokenCounter: (String) -> Int) {
    /** Persona + mensagem atual sempre; histórico mais recente que couber; descarta as mais antigas primeiro. */
    fun build(persona: String, history: List<ChatMessage>, current: String, maxTokens: Int, reservedForOutput: Int): ContextWindow
}
sealed interface ContextWindow {
    data class Fits(val included: List<ChatMessage>) : ContextWindow
    data object PersonaAndMessageTooLong : ContextWindow // 7.11
}
```

### Domínio: persona e sanitização

```kotlin
object PersonaPrompt {
    val BASE: String            // texto único, compartilhado (1.1–1.4)
    const val OFFLINE_SUFFIX: String = "\n\nModo local: responda de forma direta."
    fun forMode(mode: AssistantMode): String = if (mode == AssistantMode.OFFLINE_EDGE) BASE + OFFLINE_SUFFIX else BASE
}
```

Conteúdo de `BASE` (resumo; texto final em recurso Kotlin constante): responder só em português do Brasil; tom parceiro, ágil, prestativo e levemente descontraído; expressões naturais do sul do Brasil, no máximo 1 gíria por resposta; no máximo 3 frases de até 25 palavras, exceto em pedido de explicação detalhada ("explica melhor", "mais detalhes"); proibido Markdown, citando asteriscos e sublinhados de ênfase, cabeçalhos com `#`, marcadores de lista, tabelas, blocos de código e links `[texto](endereço)`; usar ferramentas quando o pedido for uma ação no celular.

Observação sobre 1.1 e 1.5: a persona enviada aos dois cérebros tem `BASE` idêntico; no modo `OFFLINE_EDGE` o sufixo é apenas acrescentado ao final. A nuvem nunca recebe o sufixo.

```kotlin
interface ResponseSanitizer { fun sanitize(text: String): String }

class MarkdownResponseSanitizer : ResponseSanitizer {
    // Ordem: blocos de código ``` (remove cercas, mantém conteúdo) → código inline ` →
    // links [t](u) → t → cabeçalhos ^#{1,6}\s → marcadores ^\s*([-*+•]|\d+[.)])\s →
    // linhas separadoras de tabela ^\s*\|?\s*:?-{3,}... → '|' de tabela vira espaço →
    // ênfase **x**, __x__, *x*, _x_ → x (só delimitadores pareados ou isolados de marcação) →
    // normalização de espaços em branco (colapsa e apara).
}
```

Texto "sem Markdown" é definido pelo predicado `MarkdownDetector.containsMarkdown(text)`, usando as mesmas expressões. O sanitizador é identidade quando o predicado é falso, desde que o texto já esteja com espaços normalizados; para garantir identidade em qualquer texto sem Markdown, a normalização de espaços só é aplicada nas linhas que tiveram marcação removida. A idempotência vale para todo texto.

### Domínio: memória e configurações

```kotlin
interface ConversationMemory {
    val messages: Flow<List<ChatMessage>>            // cronológica, até 10
    suspend fun restore(): List<ChatMessage>         // 10.6; corrompido → vazio (10.7)
    suspend fun append(message: ChatMessage)         // persiste e corta para 10; falha → cache em memória (10.8)
    suspend fun snapshot(): List<ChatMessage>
    suspend fun clear()                              // 10.9
    companion object { const val CAPACITY = 10 }
}

interface SettingsRepository {
    val settings: Flow<SettingsSnapshot>
    suspend fun setForcedOffline(enabled: Boolean)
    suspend fun setWakeWordEnabled(enabled: Boolean)
    suspend fun setBackgroundListeningEnabled(enabled: Boolean)
    suspend fun setPrivacyConsent(accepted: Boolean)
    suspend fun setActiveModelId(id: String?)
}

interface ApiKeyStore {
    val state: Flow<ApiKeyState>                     // None | Present(masked) | Corrupted
    suspend fun save(rawKey: String): ApiKeySaveResult
    suspend fun read(): ApiKeyReadResult             // Present(key) | None | Corrupted (apaga, 16.10)
    suspend fun remove()
}

object ApiKeyValidator {
    const val MAX_LENGTH = 256
    fun validate(input: String): ApiKeyValidation   // trim, Empty, TooLong, Valid(trimmed)
}
object ApiKeyMasker { fun mask(key: String): String } // '•' em todos exceto até os 4 últimos
```

`ApiKeyMasker` mostra os últimos `min(4, len/2)` caracteres para chaves curtas (nunca mais de 4), garantindo que uma chave de até 4 caracteres não fique toda visível.

### Domínio: conectividade, ações e parser

```kotlin
interface ConnectivityMonitor {
    val isValidatedInternet: StateFlow<Boolean>
    fun currentStatus(): NetworkStatus     // tipo (WIFI, CELLULAR, NONE) + validated
}

interface DeviceActionExecutor {
    suspend fun execute(action: DeviceAction, origin: ActionOrigin): DeviceActionResult
    val supportedTools: List<ToolDefinition>
}
enum class ActionOrigin { CLOUD, OFFLINE_PARSER }   // não altera o resultado (8.18)

interface ConfirmationGateway {
    val pending: StateFlow<PendingConfirmation?>
    suspend fun requestCallConfirmation(target: CallTarget, timeoutMillis: Long = 10_000): ConfirmationOutcome
    fun respond(outcome: ConfirmationOutcome)
}
enum class ConfirmationOutcome { CONFIRMED, DECLINED, TIMEOUT }

interface OfflineIntentParser { fun parse(text: String, now: LocalDateTime): ParseResult }
sealed interface ParseResult {
    data class Action(val action: DeviceAction) : ParseResult
    data class InvalidParameter(val actionName: String, val parameter: String, val reason: InvalidReason) : ParseResult
    data object NoIntent : ParseResult
}
enum class InvalidReason { MISSING, OUT_OF_RANGE }
```

`RegexOfflineIntentParser` normaliza o texto com `TextNormalizer` (minúsculas, sem acentos, espaços colapsados) e aplica regras em ordem de prioridade: alarme/despertador, timer/cronômetro ("daqui a"), ligação ("liga pra"), WhatsApp, lanterna, bateria, rede, data/hora, Wi-Fi, Bluetooth, configurações (com sinônimos para tela, som, bateria, armazenamento, aplicativos, localização), abrir app ("abre o", "abrir"). `PtBrTimeParser` reconhece: `HH:MM`, `HHhMM`, `HHh`, "H e meia", "H e quinze", "meio-dia", "meia-noite", números por extenso de zero a cinquenta e nove, "da manhã/da tarde/da noite"; durações "N segundos/minutos/horas", "N hora(s) e M" (M em minutos), "meia hora". Limites: horário 00:00–23:59; duração 1–86.400 s; fora disso, `InvalidParameter(OUT_OF_RANGE)`. Regras compiladas uma vez (`Regex` estático) para cumprir 50 ms (9.7).

`PhraseGenerator` (só em testes) gera frases-modelo a partir de `DeviceAction` + parâmetros, alimentando a propriedade de ida e volta (9.6).

### Lógica auxiliar de ações

```kotlin
object AppNameMatcher {
    /** 8.2–8.4: normaliza (trim, minúsculas, sem acentos); igualdade primeiro, depois "contém". */
    fun match(spoken: String, apps: List<InstalledApp>): AppMatch
}
sealed interface AppMatch {
    data class Single(val app: InstalledApp) : AppMatch
    data class Ambiguous(val candidates: List<String>) : AppMatch  // até 5, ordem alfabética
    data class NotFound(val query: String) : AppMatch
}

object PhoneNumberNormalizer {
    /** 8.11: só dígitos, sem '+', com código do país; acrescenta o código da região se ausente. */
    fun toWhatsAppNumber(raw: String, regionCountryCode: String): String?
}

object DeviceActionValidator {
    fun validate(action: DeviceAction): ValidationResult   // 8.7, 8.20
}

object TrimMemoryPolicy { fun shouldUnload(level: Int): Boolean = level == 10 || level == 15 || level >= 20 }
```

Regra de normalização de número (para números brasileiros e outros): remover tudo que não é dígito; se o original começa com `+` ou `00`, o restante já contém o código do país (remove o `00`); senão, remove zeros de prefixo de operadora/tronco (`0` inicial, e `0XX` de operadora quando o número tem 12–13 dígitos iniciados por 0) e prefixa `regionCountryCode` (ex.: `55`) se o número não começar com ele e tiver tamanho de número nacional (10–11 dígitos no Brasil). Resultado com 8–15 dígitos (E.164), senão `null` → falha.

### Execução de ações (Android)

`AndroidDeviceActionExecutor` faz `DeviceActionValidator.validate` e despacha para handlers:

| Ação | Implementação |
|---|---|
| OpenApp | `PackageManager.queryIntentActivities(ACTION_MAIN + CATEGORY_LAUNCHER)` → `AppNameMatcher` → `getLaunchIntentForPackage` |
| GetBattery | `BatteryManager.BATTERY_PROPERTY_CAPACITY` + `ACTION_BATTERY_CHANGED` (status CHARGING / FULL / outros) |
| GetNetworkStatus | `ConnectivityMonitor.currentStatus()` |
| GetCurrentDateTime | `Clock` + `ZoneId.systemDefault()`; formatado em pt-BR |
| SetAlarm / SetTimer | `AlarmClock.ACTION_SET_ALARM` (`EXTRA_HOUR`, `EXTRA_MINUTES`, `EXTRA_MESSAGE`) / `ACTION_SET_TIMER` (`EXTRA_LENGTH`, `EXTRA_MESSAGE`, `EXTRA_SKIP_UI=true`); `resolveActivity == null` → falha "sem app de relógio" |
| MakeCall | resolve contato (`ContactsContract`, comparação normalizada) → `ConfirmationGateway` → `ACTION_CALL` se `CALL_PHONE` concedida; senão `ACTION_DIAL` |
| OpenWhatsAppChat | resolve contato → `PhoneNumberNormalizer` → `https://wa.me/<n>` com `setPackage("com.whatsapp")` (ou `com.whatsapp.w4b`); não instalado → falha, sem navegador |
| SetFlashlight | `CameraManager.getCameraIdList` + `FLASH_INFO_AVAILABLE`; `setTorchMode`; `CameraAccessException` (CAMERA_IN_USE) → falha "câmera em uso"; sem flash → falha "sem flash"; sem permissão `CAMERA` (14.6) |
| OpenWifiPanel | `Settings.Panel.ACTION_WIFI` |
| OpenBluetoothSettings | `Settings.ACTION_BLUETOOTH_SETTINGS` |
| OpenSystemSettings | `GENERAL→ACTION_SETTINGS`, `DISPLAY→ACTION_DISPLAY_SETTINGS`, `SOUND→ACTION_SOUND_SETTINGS`, `BATTERY→ACTION_BATTERY_SAVER_SETTINGS` (fallback `ACTION_POWER_USAGE_SUMMARY`), `STORAGE→ACTION_INTERNAL_STORAGE_SETTINGS`, `APPS→ACTION_APPLICATION_SETTINGS`, `LOCATION→ACTION_LOCATION_SOURCE_SETTINGS` |

Activities são iniciadas com `FLAG_ACTIVITY_NEW_TASK` a partir do `ApplicationContext`. As descrições do resultado são geradas por `ResultDescriptions` (Kotlin puro), garantindo texto não vazio e com no máximo 500 caracteres (truncamento seguro).

### Tool_Definitions (Gemini `functionDeclarations`)

Enviadas em `tools[0].functionDeclarations`, com `toolConfig.functionCallingConfig.mode = "AUTO"`:

```json
[
  {"name": "open_app", "description": "Abre um aplicativo instalado pelo nome.",
   "parameters": {"type": "object", "properties": {"app_name": {"type": "string", "description": "Nome do app, ex.: Spotify"}}, "required": ["app_name"]}},
  {"name": "get_battery_status", "description": "Consulta o nível e o estado de carga da bateria.",
   "parameters": {"type": "object", "properties": {}}},
  {"name": "get_network_status", "description": "Consulta o tipo de conexão e se a internet está validada.",
   "parameters": {"type": "object", "properties": {}}},
  {"name": "get_current_datetime", "description": "Consulta a data e a hora atuais do dispositivo.",
   "parameters": {"type": "object", "properties": {}}},
  {"name": "set_alarm", "description": "Cria um alarme no app de relógio.",
   "parameters": {"type": "object", "properties": {
     "hour": {"type": "integer", "description": "Hora 0-23"},
     "minute": {"type": "integer", "description": "Minuto 0-59"},
     "label": {"type": "string", "description": "Rótulo opcional, até 100 caracteres"}},
     "required": ["hour", "minute"]}},
  {"name": "set_timer", "description": "Cria um timer.",
   "parameters": {"type": "object", "properties": {
     "duration_seconds": {"type": "integer", "description": "Duração em segundos, 1-86400"},
     "label": {"type": "string", "description": "Rótulo opcional, até 100 caracteres"}},
     "required": ["duration_seconds"]}},
  {"name": "make_call", "description": "Liga para um contato ou número; o usuário confirma antes.",
   "parameters": {"type": "object", "properties": {
     "contact_name": {"type": "string"}, "phone_number": {"type": "string"}}}},
  {"name": "open_whatsapp_chat", "description": "Abre a conversa do WhatsApp com um contato ou número.",
   "parameters": {"type": "object", "properties": {
     "contact_name": {"type": "string"}, "phone_number": {"type": "string"}}}},
  {"name": "set_flashlight", "description": "Liga ou desliga a lanterna.",
   "parameters": {"type": "object", "properties": {"on": {"type": "boolean"}}, "required": ["on"]}},
  {"name": "open_wifi_panel", "description": "Abre o painel de Wi-Fi do sistema.",
   "parameters": {"type": "object", "properties": {}}},
  {"name": "open_bluetooth_settings", "description": "Abre as configurações de Bluetooth.",
   "parameters": {"type": "object", "properties": {}}},
  {"name": "open_system_settings", "description": "Abre uma tela de configurações do sistema.",
   "parameters": {"type": "object", "properties": {"screen": {"type": "string",
     "enum": ["GENERAL", "DISPLAY", "SOUND", "BATTERY", "STORAGE", "APPS", "LOCATION"]}}, "required": ["screen"]}}
]
```

`make_call` e `open_whatsapp_chat` exigem pelo menos um dos dois campos; a ausência de ambos gera `DeviceActionResult.Failure` de parâmetro ausente. Para funções sem parâmetros, o DTO omite `parameters` se a API rejeitar objeto vazio (verificar na implementação). `ToolCallMapper.toAction(name, args: JsonObject): DeviceAction?` retorna `null` para nome desconhecido ou argumentos com tipo errado.

### Cliente REST do Gemini

```kotlin
class GeminiRestCloudLlmDataSource @Inject constructor(
    private val http: HttpClient,                 // Ktor + OkHttp, HTTPS apenas
    private val executor: DeviceActionExecutor,
    private val mapper: ToolCallMapper,
) : CloudLlmDataSource {
    // POST https://generativelanguage.googleapis.com/v1beta/models/${GeminiConfig.MODEL_ID}:generateContent
    // header "x-goog-api-key": apiKey ; Content-Type: application/json
}

object GeminiConfig {
    const val MODEL_ID = "gemini-2.5-flash"
    const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    const val CLOUD_TIMEOUT_MS = 5_000L
    const val THINKING_BUDGET = 0
    const val MAX_TOOL_CALLS = 5
}
```

Regras do cliente:

- `HttpClient` configurado com `defaultRequest { url.protocol = HTTPS }`, validação que rejeita URL `http://` antes do envio (16.4) e `network_security_config.xml` com `cleartextTrafficPermitted="false"`.
- Mapeamento de status: 200 → parse; 400/401/403 → `INVALID_KEY` (400 só quando `error.status` é `INVALID_ARGUMENT` com mensagem de chave inválida, `API_KEY_INVALID`; outros 400 → `IO` genérico tratado como fallback); 429 → `HTTP_429`; 500 → `HTTP_500`; 503 → `HTTP_503`; outros 5xx → `HTTP_500`. `SocketTimeoutException`, `IOException` → `IO`; `SSLHandshakeException`/`SSLPeerUnverifiedException`/`CertificateException` → `SSL`.
- Laço de Function Calling: `contents` cresce com o `content` do modelo (todas as partes, sem alteração, preservando `thoughtSignature`) e um `content` com role `user` contendo as partes `functionResponse {name, response: {success, description}}`. Se uma resposta trouxer várias `functionCall` em paralelo, cada uma conta para o limite de 5. Ao receber a 6ª, retorna `ToolLoopLimitExceeded` sem executá-la.
- A resposta final é a concatenação das partes `text` (ignorando partes `thought`).

### Voz

```kotlin
interface SttEngine {
    val events: Flow<SttEvent>     // Ready, Partial(text), Final(text), Error(type), End
    fun isRecognitionAvailable(): Boolean
    fun isOnDeviceAvailable(locale: String = "pt-BR"): Boolean
    fun start(preferOffline: Boolean, completeSilenceMillis: Long? = null)
    fun stop()
    fun cancel()
}
enum class SttErrorType { NO_MATCH, SPEECH_TIMEOUT, SERVICE, PERMISSION, UNAVAILABLE }

interface TtsEngine {
    val state: StateFlow<TtsState>  // Initializing, Ready(voiceInfo), Speaking, Error, NoPtBrVoice
    suspend fun initialize(): TtsInitResult
    fun speak(text: String, utteranceId: String)
    fun stop()                       // barge-in, ≤ 200 ms (QUEUE_FLUSH + stop())
}

interface WakeWordDetector {
    val detections: Flow<WakePhrase>
    fun start()
    fun stop()                       // libera microfone em ≤ 1 s
}

interface PermissionManager {
    val permissions: StateFlow<Map<AppPermission, PermissionStatus>>
    suspend fun request(permission: AppPermission): PermissionStatus  // com rationale (14.2)
    fun refresh()                    // ON_START (14.9)
}
enum class AppPermission { RECORD_AUDIO, CALL_PHONE, READ_CONTACTS, POST_NOTIFICATIONS }
enum class PermissionStatus { GRANTED, DENIED, PERMANENTLY_DENIED, NOT_REQUESTED }
```

- `AndroidSttEngine`: `SpeechRecognizer.createSpeechRecognizer` (ou `createOnDeviceSpeechRecognizer` em API 31+ quando `OFFLINE_EDGE` e disponível), `EXTRA_LANGUAGE="pt-BR"`, `EXTRA_PARTIAL_RESULTS=true`, `EXTRA_PREFER_OFFLINE=true` no modo local. Disponibilidade on-device: `SpeechRecognizer.isOnDeviceRecognitionAvailable` (API 31+) e `checkRecognitionSupport` (API 33+); em API 29–30, assume indisponível e usa `EXTRA_PREFER_OFFLINE` como melhor esforço apenas se o usuário tiver pacote offline (sinalizado como limitação). Todas as chamadas no main thread, exigência do `SpeechRecognizer`.
- `MaleVoiceSelector` (Kotlin puro, recebe `VoiceInfo(name, locale, features, isNetworkRequired)`): filtra `pt-BR`; considera masculina se `features` contém `"gender=male"` ou o nome contém marcadores conhecidos (`"male"`, `"-m-"`, `"ptd"`, `"pte"` conforme vozes do Google TTS, com lista configurável); prefere `!isNetworkRequired`. Sem masculina → voz padrão `pt-BR` + log (4.2). Sem `pt-BR` → `NoPtBrVoice` e atalho `TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA` (4.3).
- `SpeechWakeWordDetector`: reinicia o reconhecimento em laço; `WakePhraseMatcher` normaliza parciais/finais e detecta `"ei guri"`, `"e guri"`, `"hey guri"`, `"fala guri"`. Pausa quando o STT de comando está ativo. Bipe com `ToneGenerator` (`TONE_PROP_BEEP`, 150 ms). Captura acionada usa `completeSilenceMillis` e um timer de 5 s sem fala (3.8).
- `WakeWordForegroundService`: `startForeground` com `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE` (API 30+; em API 29 sem tipo); notificação persistente com ação "Desativar" (3.4, 3.6).

### ViewModels e estados de UI

```kotlin
enum class VoiceState { IDLE, LISTENING, PROCESSING, LOADING_MODEL, SPEAKING }

data class AssistantUiState(
    val voiceState: VoiceState = VoiceState.IDLE,
    val mode: AssistantMode = AssistantMode.ONLINE_CLOUD,
    val messages: List<ChatMessageUi> = emptyList(),
    val partialTranscript: String? = null,
    val inputText: String = "",                       // até 500 caracteres
    val micEnabled: Boolean = true,
    val micDisabledReason: MicDisabledReason? = null, // PERMISSION, UNAVAILABLE
    val transientMessage: UiMessage? = null,          // ex.: "Não entendi o que você falou" (≤ 80 caracteres, ≥ 3 s)
    val shortcut: UiShortcut? = null,                 // API_KEY, MODEL_MANAGEMENT, INSTALL_TTS_DATA, APP_SETTINGS
    val pendingConfirmation: PendingConfirmation? = null,
    val showPrivacyNotice: Boolean = false,
    val reducedMotion: Boolean = false,
    val focusTextInput: Boolean = false,
)

data class ApiKeyUiState(
    val input: String = "",
    val savedMasked: String? = null,                  // null = "nenhuma chave cadastrada"
    val revealing: Boolean = false,
    val validationError: ApiKeyValidationError? = null, // EMPTY, TOO_LONG
    val testInProgress: Boolean = false,
    val testResult: ConnectionTestResult? = null,
    val message: UiMessage? = null,
    val showRemoveConfirmation: Boolean = false,
) { val controlsEnabled: Boolean get() = !testInProgress }

data class ModelManagementUiState(
    val models: List<LocalModelUi> = emptyList(),     // nome, tamanho formatado, data dd/MM/aaaa, isActive
    val totalSizeLabel: String = "0 MB",
    val import: ImportState = ImportState.Idle,        // Idle | Copying(percent) | Validating | AwaitingSizeConfirmation(bytes)
    val forcedOffline: Boolean = false,
    val message: UiMessage? = null,
    val pendingDelete: String? = null,
) { val importEnabled: Boolean get() = import is ImportState.Idle }
```

Cada ViewModel mantém um `MutableStateFlow` privado e expõe `StateFlow` via `asStateFlow()` (17.5). O `AssistantViewModel` orquestra STT → `SendMessageUseCase` → `TtsEngine` e deriva `voiceState`: `LOADING_MODEL` tem prioridade sobre `PROCESSING` enquanto `localModelLoading` for `true`. Barge-in: `Modifier.pointerInput` na raiz da tela chama `tts.stop()`; acionar microfone ou detecção de wake word chama `tts.stop()` e então `stt.start()`.

### Gerenciador de modelos

```kotlin
interface ModelManager {
    val models: Flow<List<LocalModelInfo>>
    val activeModel: Flow<LocalModelInfo?>
    suspend fun precheck(file: SelectedFile, freeBytes: Long): ImportPrecheck
    fun import(source: SelectedFile): Flow<ImportProgress>   // Copying(%), Validating, Done, Failed(reason), Cancelled
    suspend fun setActive(id: String)
    suspend fun delete(id: String)
    fun activeModelPath(): String?
}

object ModelImportValidator {
    const val MAX_BYTES = 1_610_612_736L       // 1,5 GiB
    const val WARN_BYTES = 1_288_490_189L      // 1,2 GiB (1,2 × 1024³, arredondado para baixo)
    const val FREE_SPACE_MARGIN = 209_715_200L // 200 MiB
    fun precheck(fileName: String, sizeBytes: Long, freeBytes: Long): ImportPrecheck
}
sealed interface ImportPrecheck {
    data object Accept : ImportPrecheck
    data object RequiresSizeConfirmation : ImportPrecheck
    data object InvalidExtension : ImportPrecheck
    data object TooLarge : ImportPrecheck
    data class InsufficientSpace(val requiredBytes: Long) : ImportPrecheck
}

object SizeFormatter {
    /** < 1 GiB: "N MB" (0 casas); ≥ 1 GiB: "N,NN GB" (2 casas, vírgula pt-BR). */
    fun format(bytes: Long): String
}
```

Ordem das verificações em `precheck`: extensão (`.task`/`.bin`, sem diferenciar maiúsculas) → tamanho máximo → espaço livre (`size + 200 MiB`) → alerta acima de 1,2 GB. Todas antes de criar qualquer arquivo. Cópia: `ContentResolver.openInputStream` → arquivo temporário `models/<uuid>.part` em `filesDir`, buffer de 1 MiB, `ensureActive()` a cada bloco (cancelamento ≤ 2 s), progresso emitido a cada aumento de 1 ponto ou 1 s; renomeia para `<uuid>.<ext>` e valida com `LlmEngine` (carga de teste com `withTimeout(120_000)`, `close()` em `finally`). Falha ou cancelamento apaga o arquivo e não altera a lista. A importação roda em escopo do ViewModel com `Dispatchers.IO`.

`GB/MB` usam base 1024, coerente com o limite de 1.610.612.736 bytes definido nos requisitos.

### Aplicação e ciclo de vida

```kotlin
@HiltAndroidApp
class GuriApplication : Application(), ComponentCallbacks2 {
    @Inject lateinit var localLlm: LocalLlmDataSource
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); localLlm.onTrimMemory(level) }
}
```

`ProcessLifecycleOwner` dispara `PermissionManager.refresh()` e retoma/para o `WakeWordDetector` em primeiro/segundo plano.

## Data Models

### Modelos de domínio

```kotlin
enum class AssistantMode { ONLINE_CLOUD, OFFLINE_EDGE }
enum class Role { USER, ASSISTANT }

data class ChatMessage(
    val id: Long = 0,
    val role: Role,
    val text: String,
    val timestampMillis: Long,      // epoch ms (10.1)
    val mode: AssistantMode,        // modo de origem
)

sealed interface AssistantReply {
    val mode: AssistantMode
    data class Text(
        val spokenText: String,          // já sanitizado, com Fallback_Notice se aplicável
        override val mode: AssistantMode,
        val notices: Set<ReplyNotice> = emptySet(),
    ) : AssistantReply
    data class Empty(override val mode: AssistantMode) : AssistantReply   // 1.8 / 4.8
}

enum class ReplyNotice {
    FALLBACK_NOTICE_INCLUDED,
    API_KEY_MISSING_SHORTCUT,   // 5.6
    API_KEY_INVALID_WARNING,    // 5.7
    API_KEY_RESET_REQUIRED,     // 16.10
    SECURE_CONNECTION_FAILED,   // 16.5
    PRIVACY_CONSENT_REQUIRED,   // 16.8
    MODEL_MANAGEMENT_SHORTCUT,  // 6.13
    MODEL_LOAD_FAILED,          // 15.8
    ACTION_NOT_COMPLETED,       // 5.9
}

sealed interface DeviceAction {
    val toolName: String
    data class OpenApp(val appName: String) : DeviceAction { override val toolName = "open_app" }
    data object GetBatteryStatus : DeviceAction { override val toolName = "get_battery_status" }
    data object GetNetworkStatus : DeviceAction { override val toolName = "get_network_status" }
    data object GetCurrentDateTime : DeviceAction { override val toolName = "get_current_datetime" }
    data class SetAlarm(val hour: Int, val minute: Int, val label: String? = null) : DeviceAction { override val toolName = "set_alarm" }
    data class SetTimer(val durationSeconds: Int, val label: String? = null) : DeviceAction { override val toolName = "set_timer" }
    data class MakeCall(val contactName: String? = null, val phoneNumber: String? = null) : DeviceAction { override val toolName = "make_call" }
    data class OpenWhatsAppChat(val contactName: String? = null, val phoneNumber: String? = null) : DeviceAction { override val toolName = "open_whatsapp_chat" }
    data class SetFlashlight(val on: Boolean) : DeviceAction { override val toolName = "set_flashlight" }
    data object OpenWifiPanel : DeviceAction { override val toolName = "open_wifi_panel" }
    data object OpenBluetoothSettings : DeviceAction { override val toolName = "open_bluetooth_settings" }
    data class OpenSystemSettings(val screen: SettingsScreen) : DeviceAction { override val toolName = "open_system_settings" }
}
enum class SettingsScreen { GENERAL, DISPLAY, SOUND, BATTERY, STORAGE, APPS, LOCATION }

sealed interface DeviceActionResult {
    val success: Boolean
    val description: String             // não vazia, ≤ 500 caracteres (8.17)
    data class Success(override val description: String, val data: ActionData? = null) : DeviceActionResult { override val success = true }
    data class Failure(override val description: String, val reason: FailureReason) : DeviceActionResult { override val success = false }
    data class Candidates(override val description: String, val options: List<Candidate>) : DeviceActionResult { override val success = false }
}

sealed interface ActionData {
    data class Battery(val percent: Int, val charging: ChargingState) : ActionData   // 0..100
    data class Network(val type: NetworkType, val validated: Boolean) : ActionData
    data class DateTime(val day: Int, val month: Int, val year: Int, val dayOfWeek: String, val hour: Int, val minute: Int) : ActionData
    data class Flashlight(val on: Boolean) : ActionData
}
enum class ChargingState { CHARGING, NOT_CHARGING, FULL }
enum class NetworkType { WIFI, CELLULAR, NONE }
data class Candidate(val label: String, val phoneNumber: String? = null)

enum class FailureReason {
    APP_NOT_FOUND, INVALID_PARAMETER, MISSING_PARAMETER, NO_CLOCK_APP, CONTACTS_PERMISSION_DENIED,
    CONTACT_NOT_FOUND, WHATSAPP_NOT_INSTALLED, NO_FLASH, CAMERA_IN_USE, CALL_CANCELLED,
    UNSUPPORTED_FUNCTION, INVALID_NUMBER, UNKNOWN
}

data class InstalledApp(val label: String, val packageName: String)
data class NetworkStatus(val type: NetworkType, val validated: Boolean)   // validated=false se NONE (8.6)
data class CallTarget(val displayName: String?, val number: String)
data class PendingConfirmation(val target: CallTarget, val deadlineMillis: Long)

data class SettingsSnapshot(
    val forcedOffline: Boolean = false,
    val wakeWordEnabled: Boolean = false,          // padrão desligado (3.5)
    val backgroundListeningEnabled: Boolean = false,
    val privacyConsentAccepted: Boolean = false,   // aviso na primeira abertura (16.7)
    val activeModelId: String? = null,
    val themePreference: ThemePreference? = null,  // null → escuro (13.1)
)

data class LocalModelInfo(
    val id: String, val fileName: String, val sizeBytes: Long,
    val importedAtMillis: Long, val path: String, val isActive: Boolean,
)
```

### Persistência

**Room `GuriDatabase` (versão 1)**

| Tabela | Colunas |
|---|---|
| `messages` | `id INTEGER PK AUTOINCREMENT`, `role TEXT`, `text TEXT`, `timestamp_millis INTEGER`, `mode TEXT`; índice em `timestamp_millis` |
| `local_models` | `id TEXT PK`, `file_name TEXT`, `size_bytes INTEGER`, `imported_at_millis INTEGER`, `path TEXT` |

```kotlin
@Dao interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY timestamp_millis ASC, id ASC") fun observeAll(): Flow<List<MessageEntity>>
    @Insert suspend fun insert(entity: MessageEntity): Long
    @Query("DELETE FROM messages WHERE id NOT IN (SELECT id FROM messages ORDER BY timestamp_millis DESC, id DESC LIMIT :keep)")
    suspend fun trimTo(keep: Int)
    @Transaction suspend fun insertAndTrim(entity: MessageEntity, keep: Int) { insert(entity); trimTo(keep) }
    @Query("DELETE FROM messages") suspend fun clear()
}
```

Corrupção do banco (10.7): a abertura captura `SQLiteException`/`IllegalStateException`, apaga o arquivo (`context.deleteDatabase`) e recria vazio. Mensagens com `role`/`mode` desconhecidos são descartadas na leitura. Falha de gravação (10.8): `RoomConversationMemory` mantém um espelho em memória (`MutableStateFlow<List<ChatMessage>>`) que é a fonte para o contexto da sessão; a gravação falha é registrada sem texto sensível. `fallbackToDestructiveMigration` não é usado em release; migrações explícitas.

**DataStore `settings.preferences_pb`**: `forced_offline: Boolean`, `wake_word_enabled: Boolean`, `background_listening_enabled: Boolean`, `privacy_consent_accepted: Boolean`, `active_model_id: String`, `theme: String`. `CorruptionHandler` com `ReplaceFileCorruptionHandler { emptyPreferences() }`.

**DataStore `secure.preferences_pb`**: `api_key_iv: String (Base64, 12 bytes)`, `api_key_ct: String (Base64)`. Chave Keystore com alias `guri_api_key_aes`, `KeyProperties.PURPOSE_ENCRYPT or PURPOSE_DECRYPT`, `BLOCK_MODE_GCM`, `ENCRYPTION_PADDING_NONE`, `setKeySize(256)`, `setRandomizedEncryptionRequired(true)`. Gravação atômica: cifra primeiro; só grava IV+CT juntos em um único `edit {}` se a cifragem tiver sucesso (11.9). Falha de decifragem (`AEADBadTagException`, `KeyPermanentlyInvalidatedException`, chave ausente) → apaga as duas chaves e retorna `Corrupted` (16.10). O `AesGcmCipher` é separado por uma interface `SymmetricCipher` para testes de ida e volta na JVM com uma chave AES gerada por `KeyGenerator` (sem Keystore).

**Arquivos**: modelos em `filesDir/models/`. `data_extraction_rules.xml` e `backup_rules.xml` excluem `database/guri.db`, `sharedpref`/`file` do DataStore (`datastore/`) e `models/`; `allowBackup="false"`.

### DTOs da API Gemini (kotlinx.serialization)

```kotlin
@Serializable data class GenerateContentRequest(
    @SerialName("system_instruction") val systemInstruction: ContentDto,
    val contents: List<ContentDto>,
    val tools: List<ToolDto>,
    val toolConfig: ToolConfigDto = ToolConfigDto(FunctionCallingConfigDto("AUTO")),
    val generationConfig: GenerationConfigDto = GenerationConfigDto(ThinkingConfigDto(GeminiConfig.THINKING_BUDGET)),
)
@Serializable data class ContentDto(val role: String? = null, val parts: List<PartDto>)  // role: "user" | "model"
@Serializable data class PartDto(
    val text: String? = null,
    val functionCall: FunctionCallDto? = null,
    val functionResponse: FunctionResponseDto? = null,
    val thought: Boolean? = null,
    val thoughtSignature: String? = null,
)
@Serializable data class FunctionCallDto(val name: String, val args: JsonObject = JsonObject(emptyMap()))
@Serializable data class FunctionResponseDto(val name: String, val response: JsonObject)
@Serializable data class ToolDto(val functionDeclarations: List<FunctionDeclarationDto>)
@Serializable data class FunctionDeclarationDto(val name: String, val description: String, val parameters: JsonObject? = null)
@Serializable data class ToolConfigDto(val functionCallingConfig: FunctionCallingConfigDto)
@Serializable data class FunctionCallingConfigDto(val mode: String)
@Serializable data class GenerationConfigDto(val thinkingConfig: ThinkingConfigDto)
@Serializable data class ThinkingConfigDto(val thinkingBudget: Int)
@Serializable data class GenerateContentResponse(val candidates: List<CandidateDto> = emptyList())
@Serializable data class CandidateDto(val content: ContentDto? = null, val finishReason: String? = null)
@Serializable data class ErrorEnvelope(val error: ErrorDto)
@Serializable data class ErrorDto(val code: Int, val message: String, val status: String)
```

`Json { ignoreUnknownKeys = true; explicitNulls = false }` garante que campos novos da API não quebrem o parse e que partes desconhecidas do modelo sejam repassadas. Para preservar partes do modelo com campos desconhecidos, o laço guarda o `content` do modelo como `JsonElement` bruto e o reenvia sem reserialização.

Mapeamento `ChatMessage → ContentDto`: `USER → "user"`, `ASSISTANT → "model"`, `parts = [PartDto(text = message.text)]`. A mensagem atual do usuário já está persistida e é a última de `contents`.

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system-essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

Os testes de propriedade cobrem a lógica pura do domínio e o `HybridAssistantRepositoryImpl` com fontes simuladas. Critérios de UI, tempo real de hardware, desempenho (15.x) e adaptadores Android ficam com testes de exemplo, integração ou medição (ver Testing Strategy). Após a reflexão, propriedades redundantes foram fundidas: 1.1 e 1.5 numa só; 1.8 e 10.2 numa só; 6.8, 6.9 e 6.15 numa só; 12.3–12.5 e 15.2–15.4 numa só.

### Property 1: Persona idêntica com sufixo offline apenas acrescentado

*For any* sequência de pedidos e de resultados simulados da nuvem (sucesso ou qualquer Fallback_Trigger), com Forced_Offline_Mode ligado ou desligado, toda instrução de sistema recebida pelo `CloudLlmDataSource` é igual a `PersonaPrompt.BASE`, e toda instrução recebida pelo `LocalLlmDataSource` é igual a `PersonaPrompt.BASE + PersonaPrompt.OFFLINE_SUFFIX` (ou seja, começa com `BASE` caractere a caractere).

**Validates: Requirements 1.1, 1.5**

### Property 2: Sanitizador remove Markdown preservando as palavras

*For any* lista de palavras (letras, dígitos e pontuação comum, incluindo acentos) decorada aleatoriamente com ênfase, cabeçalhos `#`, marcadores de lista, tabelas, blocos de código e links `[texto](endereço)`, o resultado de `sanitize` não contém nenhum desses marcadores, links aparecem só como `texto`, e a sequência de palavras do resultado é igual à sequência de palavras original.

**Validates: Requirements 1.6**

### Property 3: Sanitizador é identidade em texto sem Markdown e idempotente

*For any* texto `t` sem nenhum elemento de Markdown (segundo `MarkdownDetector`), `sanitize(t) == t`; e *for any* texto `x`, `sanitize(sanitize(x)) == sanitize(x)`.

**Validates: Requirements 1.7**

### Property 4: Respostas vazias, com erro ou canceladas não são faladas nem persistidas

*For any* estado inicial da Conversation_Memory e *for any* resposta de modelo composta só de marcadores Markdown e espaços, ou terminada em erro ou cancelamento, o repositório retorna `AssistantReply.Empty` (ou resposta fixa de erro, sem persistir o texto do modelo), o `TtsEngine` simulado não recebe `speak`, e as mensagens do assistente na memória permanecem iguais às de antes do turno.

**Validates: Requirements 1.8, 4.8, 10.2**

### Property 5: Texto de entrada aparado é enviado exatamente uma vez

*For any* string `s` (de voz ou do campo de texto, até 500 caracteres), se `s.trim()` não for vazio o ViewModel chama `SendMessageUseCase` exatamente uma vez com `s.trim()`; caso contrário não chama.

**Validates: Requirements 2.2, 2.7**

### Property 6: Uma resposta por pedido e Fallback_Notice só no início de cada período de fallback

*For any* sequência de pedidos, cada um com um resultado simulado de nuvem escolhido entre sucesso, sem rede, chave ausente, chave inválida, timeout, IO, SSL, HTTP 429/500/503, o repositório produz exatamente uma `AssistantReply` por pedido, e o Fallback_Notice aparece exatamente na primeira resposta após cada transição `ONLINE_CLOUD → OFFLINE_EDGE` causada por Fallback_Trigger e em nenhuma outra resposta.

**Validates: Requirements 6.4, 6.8, 6.9, 6.15**

### Property 7: Recuperação para ONLINE_CLOUD em sucesso da nuvem

*For any* histórico de pedidos que deixe o modo em `OFFLINE_EDGE` com Forced_Offline_Mode desligado, um pedido seguinte cuja nuvem simulada conclua dentro do Cloud_Timeout faz o modo ser `ONLINE_CLOUD` antes da entrega e a resposta não contém Fallback_Notice.

**Validates: Requirements 6.10, 6.11**

### Property 8: Offline forçado nunca consulta rede nem nuvem

*For any* sequência de pedidos com Forced_Offline_Mode ativo, o `ConnectivityMonitor` simulado e o `CloudLlmDataSource` simulado registram zero chamadas, o modo é sempre `OFFLINE_EDGE` e nenhuma resposta contém Fallback_Notice.

**Validates: Requirements 6.12, 16.6**

### Property 9: Fluxo de modo emite só em mudança

*For any* sequência de eventos de roteamento, os valores coletados de `assistantMode` não têm dois elementos consecutivos iguais e cada valor pertence a `{ONLINE_CLOUD, OFFLINE_EDGE}`.

**Validates: Requirements 6.6**

### Property 10: Sem rede ou timeout nunca usa resposta da nuvem

*For any* pedido em que o `ConnectivityMonitor` informa rede não validada, a nuvem não é chamada; e *for any* atraso de nuvem maior que 5.000 ms (tempo virtual), a resposta entregue vem do caminho local e o conteúdo tardio da nuvem é descartado.

**Validates: Requirements 6.1, 6.2, 6.3**

### Property 11: Memória mantém as min(N, 10) mais recentes em ordem

*For any* sequência de N inserções, a Conversation_Memory contém exatamente as `min(N, 10)` últimas mensagens inseridas, em ordem cronológica.

**Validates: Requirements 10.3, 10.4**

### Property 12: Ida e volta da persistência de mensagens

*For any* `ChatMessage` (papel, texto Unicode arbitrário, timestamp em ms, modo), gravar e ler devolve papel, texto, timestamp e modo iguais.

**Validates: Requirements 10.1, 10.10**

### Property 13: Janela de contexto local

*For any* persona, mensagem atual, histórico e limite de tokens, se persona + mensagem atual couberem, `ContextWindowBuilder` inclui ambos e um sufixo contíguo do histórico (as mais recentes), em ordem cronológica, cujo total cabe no limite e tal que a próxima mensagem mais antiga não caberia; se não couberem, retorna `PersonaAndMessageTooLong` e a memória não muda.

**Validates: Requirements 7.7, 7.11, 10.5**

### Property 14: Mapeamento de onTrimMemory

*For any* inteiro `level`, `TrimMemoryPolicy.shouldUnload(level)` é verdadeiro se e só se `level == 10 || level == 15 || level >= 20`; e *for any* intercalação de `onTrimMemory` com inferências simuladas, `close()` nunca ocorre durante uma inferência e nenhuma inferência começa entre o fim da atual e o descarregamento pendente.

**Validates: Requirements 7.4, 7.6**

### Property 15: Carga única para pedidos concorrentes

*For any* número k ≥ 1 de pedidos locais concorrentes com o modelo descarregado, a fábrica de `LlmEngine` é chamada uma vez e as respostas saem na ordem de chegada; se a carga falhar, os k pedidos recebem o mesmo erro.

**Validates: Requirements 7.2, 7.10, 7.8**

### Property 16: Ida e volta do parser de intenções offline

*For any* `DeviceAction` suportada com parâmetros dentro dos limites (horário 00:00–23:59, duração 1–86.400 s), a frase gerada pelo `PhraseGenerator`, com variação aleatória de maiúsculas e acentos, é analisada para a mesma ação e os mesmos parâmetros normalizados.

**Validates: Requirements 9.1, 9.2, 9.5, 9.6**

### Property 17: Parâmetros fora dos limites são rejeitados

*For any* hora fora de 0–23, minuto fora de 0–59 ou duração fora de 1–86.400 s, tanto o parser (`InvalidParameter`) quanto o `DeviceActionValidator` rejeitam a ação, nenhum Intent é disparado e a descrição indica o parâmetro inválido; *for any* parâmetros dentro dos limites e rótulo com até 100 caracteres, o validador aceita.

**Validates: Requirements 8.7, 8.20, 9.8**

### Property 18: Texto sem intenção vai ao modelo local intacto

*For any* texto que o parser classifica como `NoIntent`, o `LocalLlmDataSource` simulado recebe exatamente o texto original como mensagem atual; e *for any* `ParseResult.Action` válido, o executor é chamado uma vez e o modelo local não é chamado.

**Validates: Requirements 9.3, 9.4, 9.9**

### Property 19: Correspondência de nome de aplicativo

*For any* lista de apps instalados e nome falado, `AppNameMatcher` compara sem maiúsculas, acentos e espaços das extremidades; retorna `Single` se houver exatamente um rótulo igual (ou, sem iguais, exatamente um que contém o nome), `Ambiguous` com no máximo 5 rótulos em ordem alfabética se houver mais de um, e `NotFound` com o nome procurado se não houver nenhum.

**Validates: Requirements 8.2, 8.3, 8.4**

### Property 20: Normalização do número para WhatsApp

*For any* número de telefone formatado com espaços, parênteses, hífens, `+` ou `00`, o resultado de `PhoneNumberNormalizer` contém só dígitos, não contém `+`, começa com um código de país e, quando o original não tinha código, começa com o código da região do dispositivo; o link gerado é `https://wa.me/<resultado>`.

**Validates: Requirements 8.11**

### Property 21: Resultado estruturado válido e independente da origem

*For any* `DeviceAction` e estado simulado do dispositivo, `execute(action, CLOUD)` e `execute(action, OFFLINE_PARSER)` produzem resultados iguais, e a descrição é não vazia e tem no máximo 500 caracteres.

**Validates: Requirements 8.17, 8.18**

### Property 22: Laço de Function Calling limitado e nomes desconhecidos não executados

*For any* sequência simulada de respostas da nuvem com chamadas de função (nomes conhecidos e desconhecidos), o executor é chamado só para nomes presentes nas Tool_Definitions, nunca mais de 5 vezes por pedido, cada chamada desconhecida recebe `functionResponse` de "função não suportada", e ao chegar a 6ª chamada o resultado é `ToolLoopLimitExceeded`; nomes e argumentos conhecidos chegam ao executor sem alteração.

**Validates: Requirements 5.4, 5.8, 5.9**

### Property 23: Pedido à nuvem contém persona, memória completa e ferramentas

*For any* conteúdo da Conversation_Memory, o `CloudRequest` contém todas as mensagens em ordem cronológica e uma Tool_Definition por Device_Action suportada.

**Validates: Requirements 5.3, 10.5**

### Property 24: Validação e máscara da API Key

*For any* string de entrada, `ApiKeyValidator` apara as extremidades e retorna `EMPTY` se o resultado for vazio, `TOO_LONG` se passar de 256 caracteres, e `Valid(trimmed)` caso contrário; após rejeição, a chave salva não muda; e *for any* chave, `ApiKeyMasker.mask` tem o mesmo comprimento e revela no máximo os 4 últimos caracteres.

**Validates: Requirements 11.2, 11.5, 11.6**

### Property 25: Ida e volta da cifra da API Key

*For any* chave válida, cifrar com AES-256-GCM e decifrar devolve a chave original, o texto armazenado não contém a chave em texto puro, e qualquer alteração de um byte do ciphertext ou do IV faz a leitura retornar `Corrupted` e apagar o valor.

**Validates: Requirements 16.1, 16.10**

### Property 26: Pré-verificação de importação de modelo

*For any* nome de arquivo, tamanho e espaço livre, `ModelImportValidator.precheck` retorna `InvalidExtension` se a extensão não for `.task`/`.bin` (sem diferenciar maiúsculas); senão `TooLarge` se tamanho > 1.610.612.736; senão `InsufficientSpace(tamanho + 209.715.200)` se o espaço livre for menor que isso; senão `RequiresSizeConfirmation` se tamanho > 1,2 GB; senão `Accept`.

**Validates: Requirements 12.3, 12.4, 12.5, 15.2, 15.3, 15.4**

### Property 27: Formatação de tamanho

*For any* número de bytes ≥ 0, `SizeFormatter.format` retorna `"N MB"` sem casas decimais quando bytes < 1 GiB e `"N,NN GB"` com duas casas quando bytes ≥ 1 GiB, e o valor exibido difere do valor real em no máximo meia unidade da última casa.

**Validates: Requirements 12.9, 12.12**

## Error Handling

| Situação | Detecção | Tratamento | Requisitos |
|---|---|---|---|
| Sem rede validada | `ConnectivityMonitor` | Fallback_Trigger `NO_NETWORK`, rota local | 6.2 |
| Timeout da nuvem | `withTimeout` sobre `CloudDeadline` | Cancela, descarta resposta tardia, rota local | 6.3, 6.4 |
| `IOException` / `SocketTimeoutException` | Ktor | Fallback_Trigger `IO` | 6.4 |
| Falha TLS | `SSLHandshakeException`, `CertificateException` | Aborta sem HTTP, `SECURE_CONNECTION_FAILED`, fallback | 16.4, 16.5 |
| HTTP 429/500/503 | status | Fallback_Trigger | 6.4 |
| HTTP 400/401/403 (chave inválida) | status + `API_KEY_INVALID` | Fallback sem nova tentativa, aviso e atalho | 5.7 |
| Chave ausente | `ApiKeyStore.read() == None` | Fallback sem chamar a nuvem, atalho para Api_Key_Screen | 5.6 |
| Chave não decifrável | `AEADBadTagException`, `KeyPermanentlyInvalidatedException` | Apaga o valor, pede nova chave, nuvem indisponível | 16.10 |
| Consentimento não aceito | `SettingsSnapshot` | Rota local sem rede, reexibe aviso | 16.7, 16.8 |
| Mais de 5 chamadas de função | contador no laço | Resposta fixa "não consegui concluir a ação" | 5.9 |
| Função desconhecida | `ToolCallMapper` retorna `null` | `functionResponse` de não suportada | 5.8 |
| Sem modelo local / falha de carga | `LocalError.NoActiveModel`, `LoadFailed` | Resposta fixa, atalho para Model_Management_Screen, nova tentativa no próximo pedido | 6.13, 7.8, 15.8 |
| Falha durante geração local | `LocalError.GenerationFailed` | Descarta parcial, resposta fixa, aceita próximo pedido | 6.14 |
| Contexto excedido | `ContextWindow.PersonaAndMessageTooLong` | Erro sem alterar memória, resposta fixa | 7.11 |
| Banco corrompido | exceção ao abrir | Recria vazio | 10.7 |
| Falha de gravação | exceção no DAO | Mantém espelho em memória na sessão | 10.8 |
| Erro de STT | `SttEvent.Error` | Ocioso em ≤ 1 s, mensagem ≤ 80 caracteres, nada enviado | 2.4 |
| TTS indisponível | `TtsInitResult` / erro de fala | Exibe texto, aviso, log, ocioso | 4.3, 4.9 |
| Permissões negadas | `PermissionManager` | Degradação por recurso (texto, discador, número direto) | 14.3, 14.4, 14.7, 14.8 |
| Falha de ação no dispositivo | `DeviceActionResult.Failure` | Resposta falada com o motivo | 8.3, 8.12, 8.14, 8.19, 8.20, 9.9 |
| Ligação recusada ou 10 s sem resposta | `ConfirmationOutcome` | Cancela, informa por voz e na tela | 16.12 |
| Importação cancelada ou falha | `ImportProgress` | Apaga arquivo parcial, lista e modelo ativo inalterados | 12.7, 12.8 |

Princípios: nenhuma exceção escapa do repositório para a UI (tudo vira `AssistantReply` ou `UiMessage`); `CancellationException` é sempre relançada; logs passam por `SafeLogger`, que em release não registra chave, textos de conversa nem números de telefone (16.2).

## Testing Strategy

### Abordagem

- **Testes de propriedade (Kotest Property, `kotest-property`):** um teste por propriedade da seção anterior, no mínimo 100 iterações (`PropTestConfig(iterations = 100)` ou mais), com geradores (`Arb`) próprios para `ChatMessage`, `DeviceAction`, textos com/sem Markdown, sequências de resultados de nuvem e números de telefone. Cada teste tem um comentário no formato: `// Feature: guri-hybrid-assistant, Property {n}: {texto da propriedade}`.
- **Testes unitários (JUnit 5):** exemplos e casos de borda: conteúdo da persona (1.2–1.4), exemplos do parser ("7 e meia", "às 18h30", "daqui a 10 minutos", "1 hora e 15", "às 25h"), mapeamento de status HTTP, `MaleVoiceSelector`, `WakePhraseMatcher`, `ViewModel`s com fakes e Turbine (estados de voz, barge-in, mensagens de erro, controles desabilitados), um teste por caso de uso (17.6).
- **Tempo virtual:** `kotlinx-coroutines-test` (`runTest`, `advanceTimeBy`) para Cloud_Timeout de 5 s, carga de 30 s, validação de 120 s, confirmação de 10 s e 5 s sem fala.
- **Fakes:** `FakeCloudLlmDataSource`, `FakeLocalLlmDataSource`, `FakeConnectivityMonitor`, `InMemoryConversationMemory`, `FakeLlmEngine`, `FakeDeviceActionExecutor`; o repositório é testado na JVM sem Robolectric (17.4).
- **Cliente REST:** Ktor `MockEngine` com respostas JSON gravadas (texto, `functionCall`, erros 400/401/403/429/500/503, partes com `thoughtSignature`).
- **Persistência:** testes de Room com banco em memória (Robolectric ou instrumentado) para Properties 11 e 12 contra a implementação real; DataStore com arquivo temporário.
- **Adaptadores Android (integração/instrumentados, 1–3 exemplos cada):** `AndroidSttEngine`, `AndroidTtsEngine`, Intents de alarme/timer/ligação/WhatsApp/configurações (Espresso-Intents), lanterna, `WakeWordForegroundService`, Keystore real (cifra/decifra), regras de backup, manifesto (permissões declaradas, sem `CAMERA`).
- **UI:** testes Compose (`createComposeRule`) para State_Indicator (rótulos, `contentDescription`, redução de animações), estado vazio, navegação e tema escuro padrão; sem PBT para renderização.
- **Arquitetura:** Konsist verifica que `domain` não importa `android.*`/`androidx.*`/`data`/`presentation` e que nenhum `MutableStateFlow` é público fora dos ViewModels (17.2, 17.5).
- **Desempenho (manual/macrobenchmark no Galaxy S20 FE):** PSS < 1,5 GB (15.1), primeiro token ≤ 3 s p90 (15.6), carga ≤ 10 s (15.7), fala ≤ 3 s p90 na nuvem (15.5), parser ≤ 50 ms em 95% de 1.000 execuções (9.7, microbenchmark), sem quadros > 700 ms (15.10, JankStats).

### Comando

`./gradlew testDebugUnitTest` executa unidade e propriedade em checkout limpo, com zero falhas (17.6). Testes instrumentados rodam com `./gradlew connectedDebugAndroidTest`.
