# Requirements Document

## Introduction

O AjudAI é um assistente de voz Android nativo, escrito em Kotlin 2.0+ com Jetpack Compose (Material 3), Clean Architecture + MVVM e injeção de dependência via Hilt (ou Koin). Pacote base: `br.com.ademar.guri`.

O aplicativo segue uma Arquitetura Híbrida Resiliente: o cérebro primário é o modelo `gemini-2.5-flash` do Google AI Studio (nuvem, free tier) com suporte a Function Calling; o cérebro secundário é um modelo local quantizado INT4 executado pela MediaPipe LLM Inference API (`com.google.mediapipe:tasks-genai`), usado como fallback automático e offline. A entrada e a saída de voz usam os serviços nativos do Android (`SpeechRecognizer` e `TextToSpeech`), sem custo adicional.

O AjudAI não tem uma personalidade única. O usuário escolhe o nome do assistente, um entre sete estilos de fala (cinco sotaques regionais brasileiros, o Mordomo e a Governanta) e a frase de ativação, que pode ser a padrão do estilo ou uma frase escrita por ele (Requisito 18). O nome "AjudAI" é o nome do aplicativo e o nome padrão do assistente até o usuário informar outro.

O dispositivo de referência é o Samsung Galaxy S20 FE (Snapdragon 865, 6 GB/8 GB de RAM).

Observações de escopo e restrições conhecidas:

- O SDK legado `com.google.ai.client.generativeai:generativeai` está descontinuado. Os requisitos aceitam o SDK legado, a API REST do Gemini (via Ktor/Retrofit) ou o SDK Firebase AI Logic como equivalentes. A escolha fica para a fase de Design.
- A partir do Android 10 (API 29), aplicativos comuns não podem ligar/desligar Wi-Fi diretamente, e a partir do Android 13 (API 33) o mesmo vale para Bluetooth. Nesses casos, o aplicativo abre o painel de configurações correspondente (Settings Panel) em vez de alternar a configuração.
- A detecção contínua de palavra de ativação (por exemplo, "Ei, AjudAI") com `SpeechRecognizer` tem custo de bateria e exige serviço em primeiro plano com tipo `microphone`. Por isso, ela é tratada como recurso opcional configurável.
- A detecção compara o texto transcrito pelo `SpeechRecognizer`, sem modelo de palavra-chave treinado. Por isso, nomes e frases personalizados funcionam sem treino, mas nomes pouco comuns em português podem ser transcritos de formas diferentes (por exemplo, "AjudAI" como "ajuda aí").
- As vozes `pt-BR` do TTS do Android não têm sotaque regional. O estilo de fala muda o vocabulário e o jeito de falar (pelo Persona_Prompt), a velocidade e o tom da voz e, no caso do Mordomo e da Governanta, o gênero da voz. A pronúncia continua a da voz instalada.
- O nome do pacote (`br.com.ademar.guri`, namespace e applicationId) permanece inalterado. Apenas o nome exibido do aplicativo passa a ser "AjudAI".

## Glossary

- **AjudAI_App**: O aplicativo Android AjudAI como um todo.
- **Assistant_Name**: Nome pelo qual o assistente se apresenta e é chamado, informado pelo usuário. Valor padrão: "AjudAI".
- **Speech_Style**: Estilo de fala ativo do assistente, com exatamente os valores `GAUCHO`, `PAULISTA`, `CARIOCA`, `BAIANO`, `MINEIRO`, `MORDOMO` e `GOVERNANTA`, descritos na Style_Table. Valor padrão: `GAUCHO`.
- **Style_Table**: Tabela do Requisito 18 que define, para cada Speech_Style, o rótulo exibido, a origem, o jeito de falar, as expressões típicas, as Default_Wake_Phrases e o Voice_Profile.
- **Voice_Profile**: Gênero da voz (masculina ou feminina), velocidade de fala e tom aplicados pelo TTS_Engine para um Speech_Style.
- **Wake_Phrase_Mode**: Origem das frases de ativação, com os valores `PADRAO` (usa as Default_Wake_Phrases do Speech_Style ativo) e `PERSONALIZADA` (usa a Custom_Wake_Phrase). Valor padrão: `PADRAO`.
- **Default_Wake_Phrases**: Frases de ativação padrão de um Speech_Style, montadas com o Assistant_Name atual (por exemplo, "Ei, {nome}").
- **Custom_Wake_Phrase**: Frase de ativação escrita pelo usuário, usada quando o Wake_Phrase_Mode for `PERSONALIZADA`.
- **Active_Wake_Phrases**: Conjunto de frases que o Wake_Word_Detector escuta no momento: as Default_Wake_Phrases do Speech_Style ativo ou apenas a Custom_Wake_Phrase, conforme o Wake_Phrase_Mode.
- **Persona_Prompt**: Texto de instrução de sistema (System Prompt) que define identidade, tom e regras de resposta do assistente, montado a partir do Assistant_Name e do Speech_Style ativos e compartilhado entre o modelo na nuvem e o modelo local.
- **Hybrid_Assistant_Repository**: Componente da camada de dados responsável por rotear cada pedido do usuário entre o Cloud_Llm_Data_Source e o Local_Llm_Data_Source e por emitir o Assistant_Mode ativo.
- **Cloud_Llm_Data_Source**: Componente que envia pedidos ao modelo `gemini-2.5-flash` do Google AI Studio, incluindo Persona_Prompt, histórico e definições de Tools.
- **Local_Llm_Data_Source**: Componente que executa inferência no dispositivo usando a MediaPipe LLM Inference API e o Local_Model_File ativo.
- **Assistant_Mode**: Estado do cérebro ativo, com os valores `ONLINE_CLOUD` (nuvem) e `OFFLINE_EDGE` (local).
- **Fallback_Trigger**: Qualquer uma das condições que provocam a troca para o Local_Llm_Data_Source: ausência de rede, `SocketTimeoutException`, `IOException`, resposta HTTP 429, 500 ou 503, ou ausência de resposta completa dentro do Cloud_Timeout.
- **Cloud_Timeout**: Tempo máximo de 5 segundos para o Cloud_Llm_Data_Source concluir um pedido.
- **Fallback_Notice**: Frase curta e natural falada no início da primeira resposta após a troca para `OFFLINE_EDGE`, com uma versão para cada Speech_Style (exemplo no estilo `GAUCHO`: "Bah, tô sem sinal aqui, assumindo no modo local.").
- **Fixed_Reply**: Texto de resposta escrito no código, e não gerado por modelo, falado em situações específicas: o Fallback_Notice e as respostas dos Requisitos 5.9, 6.13, 6.14 e 7.11, além do erro inesperado de roteamento.
- **Forced_Offline_Mode**: Opção manual do usuário que obriga o uso do Local_Llm_Data_Source em todos os pedidos.
- **Connectivity_Monitor**: Componente que informa se há rede com capacidade de internet validada (`NET_CAPABILITY_VALIDATED`).
- **STT_Engine**: Componente de reconhecimento de fala baseado em `android.speech.SpeechRecognizer`, configurado para `pt-BR`.
- **TTS_Engine**: Componente de síntese de fala baseado em `android.speech.tts.TextToSpeech`, configurado para `pt-BR` e para o Voice_Profile do Speech_Style ativo.
- **Wake_Word_Detector**: Componente opcional que escuta as Active_Wake_Phrases.
- **Voice_Settings_Screen**: Tela de configurações de voz, onde o usuário define o Assistant_Name, o Speech_Style, o Wake_Phrase_Mode, a Custom_Wake_Phrase e as opções de palavra de ativação e escuta em segundo plano.
- **Barge_In**: Interrupção imediata da fala do TTS_Engine quando o usuário toca na tela ou começa a falar.
- **Response_Sanitizer**: Componente que remove formatação Markdown (asteriscos, cerquilhas, tabelas, blocos de código, listas com marcadores) do texto antes do envio ao TTS_Engine.
- **Device_Action_Executor**: Componente que executa ações nativas no Android (abrir apps, consultar bateria, criar alarmes, fazer ligações etc.).
- **Device_Action**: Uma ação suportada pelo Device_Action_Executor, identificada por nome e parâmetros.
- **Tool_Definition**: Declaração de função (Function Calling) enviada ao modelo na nuvem para descrever uma Device_Action.
- **Offline_Intent_Parser**: Componente que identifica Device_Actions no texto do usuário por meio de regras leves (palavras-chave e expressões regulares), usado no modo `OFFLINE_EDGE`.
- **Conversation_Memory**: Armazenamento persistente das últimas 10 mensagens da conversa (usuário e assistente), usando Room ou DataStore.
- **Api_Key_Store**: Armazenamento criptografado da API Key do Google AI Studio.
- **Local_Model_File**: Arquivo de modelo local com extensão `.task` ou `.bin`, compatível com a MediaPipe LLM Inference API, armazenado no diretório interno do AjudAI_App.
- **Model_Manager**: Componente responsável por importar, validar, listar, ativar e excluir Local_Model_Files.
- **Api_Key_Screen**: Tela de configuração da API Key do Google AI Studio.
- **Model_Management_Screen**: Tela de importação e gerenciamento de Local_Model_Files.
- **Assistant_Screen**: Tela principal de conversa, com o State_Indicator e os controles de voz.
- **State_Indicator**: Elemento visual pulsante que mostra o estado de voz (ocioso, ouvindo, processando, falando) e o Assistant_Mode ativo.
- **Permission_Manager**: Componente que verifica e solicita permissões de runtime do Android.
- **Detailed_Request**: Pedido em que o usuário solicita explicitamente uma explicação detalhada (exemplos: "explica melhor", "me dá mais detalhes").

## Requirements

### Requisito 1: Persona do Assistente

**User Story:** Como usuário, quero que o assistente fale de forma curta e natural, com o nome e o estilo de fala que eu escolhi, e com o mesmo jeito em qualquer modo, para que a conversa por voz seja agradável e consistente.

#### Critérios de Aceitação

1. THE Hybrid_Assistant_Repository SHALL incluir o Persona_Prompt como instrução de sistema em todo pedido enviado ao Cloud_Llm_Data_Source e ao Local_Llm_Data_Source, sem nenhuma exceção de modo ou tipo de pedido; FOR ALL pares de Assistant_Name e Speech_Style, o Persona_Prompt SHALL ter conteúdo textual idêntico caractere a caractere em todos os pedidos feitos com esse par, exceto pelo acréscimo do critério 5.
2. THE Persona_Prompt SHALL conter instruções explícitas para que o modelo: (a) se apresente e se refira a si mesmo pelo Assistant_Name ativo; (b) responda exclusivamente em português do Brasil; (c) fale no jeito definido para o Speech_Style ativo na Style_Table, citando as expressões típicas do estilo como exemplos; (d) WHERE o Speech_Style for regional (`GAUCHO`, `PAULISTA`, `CARIOCA`, `BAIANO` ou `MINEIRO`), use no máximo 2 gírias ou expressões regionais por resposta e evite repetir a mesma expressão em respostas seguidas; e (e) WHERE o Speech_Style for `MORDOMO` ou `GOVERNANTA`, não use gírias nem expressões regionais.
3. THE Persona_Prompt SHALL instruir o modelo a responder com no máximo 3 frases por turno, cada frase com no máximo 25 palavras, exceto quando o pedido do usuário for classificado como Detailed_Request.
4. THE Persona_Prompt SHALL instruir o modelo a responder sem Markdown, citando explicitamente como proibidos: asteriscos de ênfase, sublinhados de ênfase, cabeçalhos iniciados por `#`, marcadores de lista, tabelas, blocos de código e links no formato `[texto](endereço)`.
5. WHILE o Assistant_Mode for `OFFLINE_EDGE`, THE Hybrid_Assistant_Repository SHALL acrescentar ao final do Persona_Prompt uma instrução para responder de forma direta, sem alterar nem remover nenhum trecho do Persona_Prompt original.
6. WHEN uma resposta textual for recebida de qualquer modelo, THE Response_Sanitizer SHALL, antes do envio do texto ao TTS_Engine, remover os marcadores de ênfase (asteriscos e sublinhados), os símbolos `#` de cabeçalhos, os marcadores de lista, os delimitadores de tabelas e de blocos de código, e substituir links no formato `[texto](endereço)` apenas pelo `texto`, preservando todas as palavras do conteúdo na ordem original.
7. FOR ALL textos sem Markdown (textos que não contêm nenhum dos elementos listados no critério 6), a aplicação do Response_Sanitizer SHALL produzir texto idêntico ao original, e a aplicação repetida do Response_Sanitizer SHALL produzir o mesmo resultado da primeira aplicação (idempotência).
8. IF o texto resultante do Response_Sanitizer estiver vazio ou contiver apenas espaços em branco, THEN THE Hybrid_Assistant_Repository SHALL não enviar o texto ao TTS_Engine e SHALL sinalizar uma resposta vazia ao chamador, mantendo inalterado o histórico da conversa anterior a esse turno.
9. THE Persona_Prompt SHALL ser formado por um trecho comum, idêntico em todos os Speech_Styles (critérios 2b, 3 e 4 e a instrução de uso das ferramentas), e por um trecho de estilo, que contém somente o Assistant_Name e as instruções do Speech_Style ativo; o trecho de estilo de um Speech_Style SHALL NOT citar expressões típicas de outro Speech_Style.
10. WHEN o usuário alterar o Assistant_Name ou o Speech_Style, THE Hybrid_Assistant_Repository SHALL usar o Persona_Prompt atualizado a partir do próximo pedido recebido, SHALL concluir com o Persona_Prompt anterior um pedido que já estiver em andamento e SHALL manter inalterada a Conversation_Memory.

### Requisito 2: Entrada de Voz (STT)

**User Story:** Como usuário, quero falar com o AjudAI em português, apertando um botão ou chamando por ele, para que eu possa usá-lo sem digitar.

#### Critérios de Aceitação

1. WHEN o usuário tocar no botão de microfone da Assistant_Screen enquanto o STT_Engine não estiver reconhecendo fala, THE STT_Engine SHALL iniciar o reconhecimento de fala com o idioma `pt-BR`, e THE AjudAI_App SHALL colocar o State_Indicator no estado de escuta em até 500 ms após o toque.
2. WHEN o STT_Engine produzir um resultado final de reconhecimento contendo pelo menos 1 caractere que não seja espaço em branco, THE AjudAI_App SHALL enviar o texto reconhecido, sem espaços em branco no início e no fim, ao Hybrid_Assistant_Repository exatamente uma vez por resultado final; IF o resultado final estiver vazio ou contiver apenas espaços em branco, THEN THE AjudAI_App SHALL não enviar nada ao Hybrid_Assistant_Repository e SHALL tratar o caso como erro de "sem correspondência" conforme o critério 4.
3. WHILE o STT_Engine estiver reconhecendo fala, THE STT_Engine SHALL publicar cada resultado parcial para a Assistant_Screen, que SHALL exibi-lo em até 300 ms após o recebimento, substituindo o resultado parcial anterior, e SHALL remover o texto parcial quando o resultado final for produzido ou ocorrer erro.
4. IF o STT_Engine retornar erro de reconhecimento (sem correspondência, timeout de fala ou erro do serviço), THEN THE AjudAI_App SHALL retornar o State_Indicator ao estado ocioso em até 1 segundo, SHALL exibir uma mensagem de falha de no máximo 80 caracteres indicando que a fala não foi reconhecida, visível por pelo menos 3 segundos, SHALL não enviar nenhum texto ao Hybrid_Assistant_Repository e SHALL manter o botão de microfone habilitado para nova tentativa.
5. IF o serviço de reconhecimento de fala estiver indisponível no dispositivo, ou o Assistant_Mode for `OFFLINE_EDGE` e o reconhecimento no dispositivo para `pt-BR` não estiver disponível, THEN THE AjudAI_App SHALL exibir uma mensagem informando a indisponibilidade do reconhecimento de voz, SHALL desabilitar o botão de microfone e SHALL colocar o foco no campo de entrada de texto da Assistant_Screen.
6. WHERE o reconhecimento no dispositivo (`EXTRA_PREFER_OFFLINE`) estiver disponível para `pt-BR`, WHILE o Assistant_Mode for `OFFLINE_EDGE`, THE STT_Engine SHALL usar exclusivamente o reconhecimento no dispositivo, sem enviar áudio por rede.
7. THE Assistant_Screen SHALL oferecer um campo de entrada de texto como alternativa à voz, aceitando até 500 caracteres, e WHEN o usuário enviar um texto com pelo menos 1 caractere que não seja espaço em branco, THE AjudAI_App SHALL encaminhá-lo ao Hybrid_Assistant_Repository da mesma forma que o texto reconhecido por voz.
8. IF o usuário tocar no botão de microfone da Assistant_Screen enquanto o STT_Engine estiver reconhecendo fala, THEN THE STT_Engine SHALL encerrar o reconhecimento, THE AjudAI_App SHALL não enviar resultados parciais ao Hybrid_Assistant_Repository e SHALL retornar o State_Indicator ao estado ocioso em até 1 segundo.
9. IF a permissão de microfone não tiver sido concedida ao AjudAI_App quando o usuário tocar no botão de microfone, THEN THE AjudAI_App SHALL solicitar a permissão ao usuário, e IF o usuário negar a permissão, THEN THE AjudAI_App SHALL exibir uma mensagem informando que o microfone é necessário para a entrada de voz, SHALL manter o State_Indicator no estado ocioso e SHALL colocar o foco no campo de entrada de texto.
10. WHERE a palavra de ativação estiver habilitada nas configurações, WHEN o Wake_Word_Detector detectar uma das Active_Wake_Phrases (Requisito 3) com a Assistant_Screen em primeiro plano, THE STT_Engine SHALL iniciar o reconhecimento de fala com o idioma `pt-BR` com o mesmo comportamento do critério 1.

### Requisito 3: Palavra de Ativação (Opcional)

**User Story:** Como usuário, quero chamar o assistente por uma frase padrão do estilo escolhido (por exemplo, "Ei, AjudAI") ou por uma frase escrita por mim, para que eu possa usá-lo sem tocar no celular.

#### Critérios de Aceitação

1. WHERE a palavra de ativação estiver habilitada nas configurações, WHILE o AjudAI_App estiver em primeiro plano e o STT_Engine não estiver capturando um comando, THE Wake_Word_Detector SHALL escutar continuamente as Active_Wake_Phrases.
2. WHERE a palavra de ativação estiver habilitada, WHEN o Wake_Word_Detector detectar uma frase de ativação, THE STT_Engine SHALL iniciar a captura do comando do usuário em até 500 milissegundos após o fim da frase de ativação.
3. WHERE a palavra de ativação estiver habilitada, WHEN o Wake_Word_Detector detectar uma frase de ativação, THE AjudAI_App SHALL reproduzir um sinal sonoro de duração máxima de 1 segundo indicando que o STT_Engine está pronto para receber o comando.
4. WHERE a palavra de ativação e a escuta em segundo plano estiverem habilitadas, WHILE o AjudAI_App estiver em segundo plano, THE AjudAI_App SHALL executar o Wake_Word_Detector em um serviço em primeiro plano do tipo `microphone` com notificação persistente que indica que a escuta está ativa e oferece uma ação para desativá-la.
5. THE AjudAI_App SHALL manter a palavra de ativação e a escuta em segundo plano desabilitadas por padrão na primeira execução, e SHALL preservar a escolha do usuário após o fechamento e a reabertura do AjudAI_App.
6. WHERE a palavra de ativação estiver habilitada, WHEN o usuário desabilitar a opção nas configurações ou pela ação da notificação persistente, THE Wake_Word_Detector SHALL parar a escuta e liberar o microfone em até 1 segundo, e THE AjudAI_App SHALL remover a notificação persistente no mesmo intervalo.
7. IF o usuário tentar habilitar a palavra de ativação e a permissão de microfone não estiver concedida ou for negada, THEN THE AjudAI_App SHALL manter a palavra de ativação desabilitada e exibir uma mensagem indicando que a permissão de microfone é necessária.
8. IF o STT_Engine não detectar fala em até 5 segundos após o início da captura acionada pela palavra de ativação, THEN THE STT_Engine SHALL encerrar a captura sem executar nenhum comando, e THE Wake_Word_Detector SHALL retomar a escuta das frases de ativação.
9. WHEN o Wake_Word_Detector comparar um texto transcrito com as Active_Wake_Phrases, THE Wake_Word_Detector SHALL ignorar maiúsculas, minúsculas, acentos e pontuação e SHALL exigir que as palavras da frase apareçam inteiras e consecutivas no texto, de modo que "Ei, AjudAI" corresponda a "ei ajudai, que horas são" e não corresponda a "ei ajudaria".
10. WHEN o Wake_Word_Detector comparar o trecho do Assistant_Name de uma Default_Wake_Phrase, THE Wake_Word_Detector SHALL ignorar também os espaços dentro do nome, de modo que o nome "AjudAI" corresponda às transcrições "ajudai" e "ajuda ai".
11. WHEN o Wake_Word_Detector comparar a interjeição "Ei" de uma Default_Wake_Phrase, THE Wake_Word_Detector SHALL aceitar também as transcrições "e" e "hey" no lugar de "ei".
12. WHEN o Assistant_Name, o Speech_Style, o Wake_Phrase_Mode ou a Custom_Wake_Phrase forem alterados com a palavra de ativação habilitada, THE Wake_Word_Detector SHALL passar a escutar as novas Active_Wake_Phrases em até 1 segundo após o salvamento, sem exigir que o usuário desabilite e habilite a palavra de ativação nem reinicie o AjudAI_App, e SHALL deixar de reconhecer as frases anteriores no mesmo intervalo.
13. WHILE a notificação persistente do critério 4 estiver visível, THE AjudAI_App SHALL exibir nela as Active_Wake_Phrases atuais, atualizadas em até 1 segundo após qualquer alteração do critério 12.

### Requisito 4: Saída de Voz (TTS) e Barge-In

**User Story:** Como usuário, quero ouvir as respostas numa voz natural que combine com o estilo de fala escolhido e poder interromper o assistente a qualquer momento, para que a conversa flua como com uma pessoa.

#### Critérios de Aceitação

1. WHEN o TTS_Engine for inicializado ou o Speech_Style mudar, THE TTS_Engine SHALL selecionar, entre as vozes instaladas no dispositivo cujo idioma seja `pt-BR`, uma voz identificada com o gênero do Voice_Profile do Speech_Style ativo (masculina ou feminina) pelos metadados ou pelo nome da voz informados pelo sistema, dando preferência a vozes que funcionam sem conexão de rede quando houver mais de uma candidata.
2. IF nenhuma voz `pt-BR` identificada com o gênero do Voice_Profile ativo estiver instalada, THEN THE TTS_Engine SHALL usar a voz `pt-BR` padrão do dispositivo e registrar no log uma entrada indicando qual gênero de voz não foi encontrado.
3. IF nenhuma voz `pt-BR` estiver instalada, THEN THE AjudAI_App SHALL exibir a resposta em texto na Assistant_Screen sem reproduzir áudio e exibir um atalho que, ao ser tocado, abre a tela do sistema para instalação de dados de voz.
4. WHEN o Hybrid_Assistant_Repository entregar uma resposta com texto sanitizado pelo Response_Sanitizer contendo ao menos 1 caractere diferente de espaço, THE TTS_Engine SHALL iniciar a fala desse texto em até 500 ms após a entrega, e THE AjudAI_App SHALL exibir o mesmo texto na Assistant_Screen.
5. WHILE o TTS_Engine estiver falando, WHEN o usuário tocar em qualquer ponto da Assistant_Screen, THE TTS_Engine SHALL interromper a fala em até 200 ms, descartar o trecho restante sem retomá-lo e manter o texto completo da resposta visível na Assistant_Screen.
6. WHILE o TTS_Engine estiver falando, WHEN o usuário acionar o microfone ou o Wake_Word_Detector detectar uma frase de ativação, THE TTS_Engine SHALL interromper a fala em até 200 ms e THE STT_Engine SHALL iniciar o reconhecimento em até 300 ms após a interrupção da fala.
7. WHEN o TTS_Engine concluir ou interromper a fala, THE AjudAI_App SHALL atualizar o State_Indicator em até 200 ms para o estado ouvindo, se o STT_Engine tiver iniciado o reconhecimento, ou para o estado ocioso em todos os demais casos.
8. IF o texto sanitizado pelo Response_Sanitizer estiver vazio ou contiver apenas espaços, THEN THE TTS_Engine SHALL não iniciar a fala, e THE AjudAI_App SHALL manter o State_Indicator no estado ocioso.
9. IF o TTS_Engine falhar na inicialização ou retornar erro durante a fala, THEN THE AjudAI_App SHALL exibir o texto completo da resposta na Assistant_Screen, exibir uma mensagem indicando que a saída de voz não está disponível, registrar o erro no log e atualizar o State_Indicator para o estado ocioso.
10. WHEN o TTS_Engine iniciar a fala de uma resposta, THE TTS_Engine SHALL aplicar a velocidade de fala e o tom do Voice_Profile do Speech_Style ativo, ambos com valores entre 0,8 e 1,2 (1,0 é o padrão do motor), definidos na fase de Design para cada Speech_Style.
11. WHEN o usuário alterar o Speech_Style enquanto o TTS_Engine estiver falando, THE TTS_Engine SHALL concluir a fala atual com o Voice_Profile anterior e SHALL aplicar o novo Voice_Profile a partir da próxima fala, sem exigir reinício do AjudAI_App.

### Requisito 5: Cérebro Primário na Nuvem

**User Story:** Como usuário, quero que o AjudAI use o Gemini na nuvem sempre que possível, para que eu receba respostas de melhor qualidade e possa pedir ações no celular.

#### Critérios de Aceitação

1. THE Cloud_Llm_Data_Source SHALL usar o modelo `gemini-2.5-flash` do Google AI Studio em todos os pedidos enviados à nuvem.
2. THE Cloud_Llm_Data_Source SHALL ser implementável por meio do SDK `com.google.ai.client.generativeai`, da API REST do Gemini ou do SDK Firebase AI Logic, com a escolha definida na fase de Design.
3. WHEN o Hybrid_Assistant_Repository enviar um pedido à nuvem, THE Cloud_Llm_Data_Source SHALL incluir no pedido o Persona_Prompt, todas as mensagens armazenadas na Conversation_Memory no momento do envio, na ordem cronológica, e uma Tool_Definition para cada Device_Action suportada pelo Device_Action_Executor.
4. WHEN o modelo na nuvem retornar uma chamada de função cujo nome corresponda a uma das Tool_Definitions enviadas, THE Cloud_Llm_Data_Source SHALL repassar o nome e os argumentos da função, sem alteração, ao Device_Action_Executor.
5. WHEN o Device_Action_Executor concluir uma Device_Action solicitada pela nuvem, com sucesso ou com falha, THE Cloud_Llm_Data_Source SHALL enviar ao modelo o resultado da ação, indicando sucesso ou o motivo da falha, e repassar a resposta final em texto do modelo ao Hybrid_Assistant_Repository.
6. IF nenhuma API Key estiver armazenada no Api_Key_Store no momento em que o usuário envia um pedido, THEN THE Hybrid_Assistant_Repository SHALL tratar o pedido como Fallback_Trigger sem enviar nenhum pedido à nuvem, e THE AjudAI_App SHALL exibir um atalho para a Api_Key_Screen junto à resposta.
7. IF o modelo na nuvem retornar HTTP 400, 401 ou 403 indicando API Key inválida, THEN THE Hybrid_Assistant_Repository SHALL usar o Local_Llm_Data_Source para o mesmo pedido, sem nova tentativa na nuvem, e THE AjudAI_App SHALL exibir um aviso de API Key inválida com atalho para a Api_Key_Screen, mantendo a mensagem do usuário na Conversation_Memory.
8. IF o modelo na nuvem retornar uma chamada de função cujo nome não corresponda a nenhuma das Tool_Definitions enviadas, THEN THE Cloud_Llm_Data_Source SHALL não acionar o Device_Action_Executor e SHALL enviar ao modelo um resultado indicando que a função não é suportada.
9. IF o modelo na nuvem retornar mais de 5 chamadas de função consecutivas para um mesmo pedido do usuário, THEN THE Cloud_Llm_Data_Source SHALL interromper o ciclo sem executar a 6ª chamada e THE AjudAI_App SHALL exibir ao usuário uma mensagem indicando que a ação não pôde ser concluída.

### Requisito 6: Roteamento Híbrido e Fallback Automático

**User Story:** Como usuário, quero que o AjudAI continue me respondendo quando a internet ou a API falharem, para que eu nunca fique sem assistente.

#### Critérios de Aceitação

1. WHEN um pedido do usuário for recebido e o Forced_Offline_Mode estiver desativado, THE Hybrid_Assistant_Repository SHALL consultar o Connectivity_Monitor antes de chamar o Cloud_Llm_Data_Source e SHALL chamar o Cloud_Llm_Data_Source somente se o Connectivity_Monitor informar rede com internet validada.
2. IF o Connectivity_Monitor informar ausência de rede com internet validada no momento do pedido, THEN THE Hybrid_Assistant_Repository SHALL tratar a condição como Fallback_Trigger e SHALL enviar o pedido ao Local_Llm_Data_Source sem chamar o Cloud_Llm_Data_Source.
3. IF o Cloud_Timeout de 5 segundos, contado a partir do envio do pedido ao Cloud_Llm_Data_Source, for atingido sem resposta completa, THEN THE Hybrid_Assistant_Repository SHALL cancelar o pedido à nuvem, SHALL descartar qualquer resposta da nuvem que chegue depois do cancelamento e SHALL tratar o cancelamento como Fallback_Trigger.
4. IF ocorrer um Fallback_Trigger durante um pedido à nuvem, THEN THE Hybrid_Assistant_Repository SHALL reenviar o mesmo texto de pedido ao Local_Llm_Data_Source sem exigir nova ação do usuário e SHALL descartar sem entregar ao usuário qualquer conteúdo parcial já recebido da nuvem para esse pedido.
5. WHEN o Hybrid_Assistant_Repository trocar para o Local_Llm_Data_Source por Fallback_Trigger, THE Hybrid_Assistant_Repository SHALL iniciar o pedido local em até 100 ms após a detecção do Fallback_Trigger, excluindo o tempo de carga do Local_Model_File.
6. THE Hybrid_Assistant_Repository SHALL expor o Assistant_Mode ativo como um fluxo observável (Flow) com exatamente os valores `ONLINE_CLOUD` e `OFFLINE_EDGE`, emitindo um novo valor somente quando o Assistant_Mode mudar.
7. WHEN o Assistant_Mode mudar, THE State_Indicator SHALL exibir o novo Assistant_Mode em até 300 ms após a emissão do novo valor no fluxo.
8. WHEN a primeira resposta após uma troca de `ONLINE_CLOUD` para `OFFLINE_EDGE` causada por Fallback_Trigger for entregue, THE Hybrid_Assistant_Repository SHALL iniciar o texto falado com o Fallback_Notice do Speech_Style ativo antes do conteúdo gerado pelo Local_Llm_Data_Source.
9. WHILE o Assistant_Mode permanecer `OFFLINE_EDGE` após a primeira resposta com Fallback_Notice, THE Hybrid_Assistant_Repository SHALL entregar as respostas seguintes sem Fallback_Notice, inclusive quando uma nova tentativa à nuvem terminar em novo Fallback_Trigger.
10. WHILE o Assistant_Mode for `OFFLINE_EDGE` e o Forced_Offline_Mode estiver desativado, WHEN um novo pedido do usuário for recebido, THE Hybrid_Assistant_Repository SHALL aplicar os critérios 1 e 2 e SHALL tentar o Cloud_Llm_Data_Source primeiro se o Connectivity_Monitor informar rede com internet validada.
11. WHEN o Cloud_Llm_Data_Source concluir um pedido com resposta completa dentro do Cloud_Timeout enquanto o Assistant_Mode for `OFFLINE_EDGE`, THE Hybrid_Assistant_Repository SHALL alterar o Assistant_Mode para `ONLINE_CLOUD` antes de entregar essa resposta e SHALL entregá-la sem Fallback_Notice.
12. WHILE o Forced_Offline_Mode estiver ativado, THE Hybrid_Assistant_Repository SHALL enviar todos os pedidos ao Local_Llm_Data_Source sem consultar o Connectivity_Monitor nem chamar o Cloud_Llm_Data_Source, SHALL manter o Assistant_Mode em `OFFLINE_EDGE` e SHALL entregar as respostas sem Fallback_Notice.
13. IF o Local_Llm_Data_Source estiver indisponível (sem Local_Model_File ativo ou com falha de carga) no momento em que um pedido for encaminhado a ele, por fallback ou por Forced_Offline_Mode, THEN THE Hybrid_Assistant_Repository SHALL entregar, como a única resposta desse pedido, uma resposta fixa informando que não há conexão nem modelo local disponível, SHALL manter o Assistant_Mode em `OFFLINE_EDGE`, e THE AjudAI_App SHALL exibir um atalho para a Model_Management_Screen.
14. IF o Local_Llm_Data_Source falhar durante a geração de uma resposta já iniciada, THEN THE Hybrid_Assistant_Repository SHALL descartar o conteúdo parcial, SHALL entregar como a única resposta desse pedido uma resposta fixa informando que o assistente não conseguiu responder, SHALL manter o Assistant_Mode em `OFFLINE_EDGE` e SHALL aceitar o próximo pedido do usuário sem reinício do AjudAI_App.
15. FOR ALL sequências de resultados da nuvem (sucesso ou Fallback_Trigger), o Hybrid_Assistant_Repository SHALL produzir exatamente uma resposta por pedido do usuário, e o Fallback_Notice SHALL aparecer somente na primeira resposta de cada período contínuo em `OFFLINE_EDGE` iniciado por Fallback_Trigger (propriedade testável com fontes de dados simuladas).

### Requisito 7: Cérebro Secundário Local (MediaPipe)

**User Story:** Como usuário, quero um modelo local que funcione sem internet e sem travar o celular, para que o AjudAI seja confiável em qualquer lugar.

#### Critérios de Aceitação

1. THE Local_Llm_Data_Source SHALL executar inferência por meio da MediaPipe LLM Inference API (`com.google.mediapipe:tasks-genai`) usando o Local_Model_File ativo, sem exigir conexão de rede durante a carga ou a inferência.
2. WHEN o primeiro pedido for roteado ao modo local ou o Forced_Offline_Mode for ativado, e o Local_Model_File não estiver carregado, THE Local_Llm_Data_Source SHALL iniciar a carga do Local_Model_File (inicialização sob demanda), e THE Local_Llm_Data_Source SHALL NOT carregar o Local_Model_File na inicialização do AjudAI_App nem enquanto nenhum desses dois eventos tiver ocorrido.
3. WHILE o Local_Model_File estiver sendo carregado, THE State_Indicator SHALL exibir o estado "carregando modelo local" e, ao fim da carga com sucesso ou falha, SHALL deixar de exibir esse estado em até 1 segundo.
4. WHEN o AjudAI_App receber `onTrimMemory` com nível `TRIM_MEMORY_RUNNING_LOW` (10), `TRIM_MEMORY_RUNNING_CRITICAL` (15) ou qualquer nível maior ou igual a `TRIM_MEMORY_UI_HIDDEN` (20), THE Local_Llm_Data_Source SHALL chamar `close()` na instância do modelo e liberar as referências associadas, e níveis menores que 10 (por exemplo, `TRIM_MEMORY_RUNNING_MODERATE`) SHALL NOT disparar o descarregamento.
5. IF um pedido local for recebido após o descarregamento do modelo, THEN THE Local_Llm_Data_Source SHALL recarregar o Local_Model_File e processar o pedido somente depois que a recarga terminar com sucesso, aplicando o critério 8 se a recarga falhar.
6. WHILE uma inferência local estiver em andamento, THE Local_Llm_Data_Source SHALL adiar o descarregamento solicitado pelo critério 4 e SHALL executá-lo assim que a inferência terminar ou for cancelada, sem iniciar outra inferência entre o fim da atual e o descarregamento.
7. WHEN o Local_Llm_Data_Source montar um pedido, THE Local_Llm_Data_Source SHALL incluir sempre o Persona_Prompt e a mensagem atual do usuário e, no espaço restante do limite de tokens de contexto configurado para o modelo, as mensagens mais recentes da Conversation_Memory em ordem cronológica, descartando primeiro as mais antigas que não couberem.
8. IF a carga do Local_Model_File falhar (arquivo corrompido, formato incompatível, `OutOfMemoryError` ou carga não concluída em 30 segundos), THEN THE Local_Llm_Data_Source SHALL liberar os recursos alocados, reportar ao Hybrid_Assistant_Repository um erro que identifique a causa da falha, manter o AjudAI_App em execução sem encerramento forçado e tentar a carga novamente no próximo pedido local.
9. THE Local_Llm_Data_Source SHALL executar carga e inferência fora da thread principal, de modo que a interface do AjudAI_App continue respondendo a toques durante essas operações e nenhum diálogo "O app não está respondendo" (ANR) seja exibido.
10. IF um ou mais pedidos locais forem recebidos enquanto o Local_Model_File estiver sendo carregado, THEN THE Local_Llm_Data_Source SHALL realizar uma única carga e processar esses pedidos na ordem de chegada após a carga terminar com sucesso, ou reportar a todos eles a falha de carga ao Hybrid_Assistant_Repository conforme o critério 8.
11. IF o Persona_Prompt somado à mensagem atual do usuário exceder o limite de tokens de contexto configurado para o modelo, THEN THE Local_Llm_Data_Source SHALL deixar de executar a inferência e reportar ao Hybrid_Assistant_Repository um erro indicando que o limite de contexto foi excedido, sem alterar a Conversation_Memory.

### Requisito 8: Ações Nativas no Dispositivo

**User Story:** Como usuário, quero pedir por voz para abrir apps, ver a bateria, criar alarmes, ligar e acessar configurações, para que o AjudAI faça coisas por mim no celular.

#### Critérios de Aceitação

1. THE Device_Action_Executor SHALL suportar as Device_Actions: abrir aplicativo pelo nome, consultar nível de bateria, consultar status de rede, consultar data e hora atuais, criar alarme, criar timer, fazer ligação, abrir conversa no WhatsApp, ligar/desligar lanterna, abrir painel de Wi-Fi, abrir configurações de Bluetooth e abrir telas de configurações do sistema (configurações gerais, tela, som, bateria, armazenamento, aplicativos e localização).
2. WHEN a Device_Action "abrir aplicativo" for solicitada, THE Device_Action_Executor SHALL comparar o nome falado com os rótulos dos aplicativos instalados que possuem atividade de launcher, sem diferenciar maiúsculas, minúsculas ou acentos e ignorando espaços nas extremidades, considerando correspondente o rótulo igual ao nome normalizado ou, se nenhum for igual, o rótulo que contém o nome normalizado, e abrir o aplicativo quando houver exatamente uma correspondência.
3. IF nenhum aplicativo instalado com atividade de launcher corresponder ao nome solicitado, THEN THE Device_Action_Executor SHALL retornar um resultado de falha contendo o nome procurado, sem abrir nenhum aplicativo.
4. IF mais de um aplicativo instalado corresponder ao nome solicitado, THEN THE Device_Action_Executor SHALL retornar, sem abrir nenhum aplicativo, a lista de no máximo 5 candidatos, com seus rótulos em ordem alfabética, para que o assistente pergunte ao usuário qual abrir.
5. WHEN a Device_Action "consultar bateria" for solicitada, THE Device_Action_Executor SHALL retornar o percentual de carga como número inteiro de 0 a 100 e o estado de carregamento como um dos valores: carregando, não carregando ou carga completa.
6. WHEN a Device_Action "consultar status de rede" for solicitada, THE Device_Action_Executor SHALL retornar o tipo de conexão ativa (Wi-Fi, dados móveis ou nenhuma) e se a internet está validada pelo sistema Android (verdadeiro ou falso), retornando falso quando o tipo for nenhuma.
7. WHEN a Device_Action "criar alarme" ou "criar timer" for solicitada com parâmetros válidos (alarme: hora de 0 a 23 e minuto de 0 a 59; timer: duração de 1 a 86.400 segundos; rótulo opcional de até 100 caracteres), THE Device_Action_Executor SHALL disparar o Intent `AlarmClock.ACTION_SET_ALARM` ou `AlarmClock.ACTION_SET_TIMER` com o horário ou a duração e o rótulo informados.
8. WHEN a Device_Action "fazer ligação" for solicitada com a permissão `CALL_PHONE` concedida e o usuário tiver confirmado a ligação conforme o Requisito 16, critério 11, THE Device_Action_Executor SHALL iniciar a chamada com `Intent.ACTION_CALL` para o número resolvido.
9. IF a Device_Action "fazer ligação" for solicitada e a permissão `CALL_PHONE` estiver negada, THEN THE Device_Action_Executor SHALL abrir o discador com `Intent.ACTION_DIAL` e o número preenchido, sem iniciar a chamada.
10. WHEN a Device_Action de ligação ou de WhatsApp receber um nome de contato e a permissão `READ_CONTACTS` estiver concedida, THE Device_Action_Executor SHALL resolver o número pelos contatos do dispositivo comparando o nome sem diferenciar maiúsculas, minúsculas ou acentos e, se houver mais de um contato ou mais de um número correspondente, SHALL retornar a lista de no máximo 5 candidatos (nome e número) para que o assistente pergunte ao usuário qual usar, sem executar a ação.
11. WHEN a Device_Action "abrir conversa no WhatsApp" for solicitada, THE Device_Action_Executor SHALL abrir a conversa pelo link `https://wa.me/<número>` com o número em formato internacional contendo apenas dígitos, código do país incluído e sem o sinal "+", acrescentando o código de país da região do dispositivo quando o número resolvido não o contiver.
12. IF a Device_Action "abrir conversa no WhatsApp" for solicitada e o WhatsApp não estiver instalado, THEN THE Device_Action_Executor SHALL retornar um resultado de falha informando a ausência do aplicativo, sem abrir o navegador.
13. WHEN a Device_Action "lanterna" for solicitada com o estado desejado (ligar ou desligar), THE Device_Action_Executor SHALL aplicar esse estado à lanterna via `CameraManager.setTorchMode` e retornar sucesso indicando o estado resultante.
14. IF o dispositivo não possuir flash de câmera ou a câmera estiver em uso por outro aplicativo, THEN THE Device_Action_Executor SHALL retornar um resultado de falha informando qual dos dois motivos impediu a ação, sem alterar o estado da lanterna.
15. WHEN a Device_Action de Wi-Fi for solicitada, THE Device_Action_Executor SHALL abrir o painel `Settings.Panel.ACTION_WIFI`, disponível em todas as versões suportadas (Android 10 ou superior).
16. WHEN a Device_Action de Bluetooth for solicitada, THE Device_Action_Executor SHALL abrir a tela `Settings.ACTION_BLUETOOTH_SETTINGS` em todas as versões suportadas (Android 10 ou superior), sem ligar ou desligar o Bluetooth diretamente.
17. THE Device_Action_Executor SHALL retornar para toda Device_Action, inclusive nos casos de falha e de lista de candidatos, um resultado estruturado contendo o indicador de sucesso ou falha e uma descrição textual não vazia de até 500 caracteres, usado pelo modelo para compor a resposta falada.
18. THE Device_Action_Executor SHALL ser executável a partir de chamadas de função da nuvem e a partir do Offline_Intent_Parser, com o mesmo contrato de entrada e saída, de modo que a mesma Device_Action com os mesmos parâmetros produza o mesmo resultado estruturado nas duas origens.
19. IF a Device_Action de ligação ou de WhatsApp receber um nome de contato e a permissão `READ_CONTACTS` estiver negada ou nenhum contato corresponder ao nome, THEN THE Device_Action_Executor SHALL retornar um resultado de falha indicando qual dos dois motivos ocorreu e o nome procurado, sem iniciar ligação, abrir o discador ou abrir o WhatsApp.
20. IF a Device_Action "criar alarme" ou "criar timer" for solicitada com parâmetros fora dos limites do critério 7 ou nenhum aplicativo de relógio instalado puder tratar o Intent, THEN THE Device_Action_Executor SHALL retornar um resultado de falha indicando o parâmetro inválido ou a ausência de aplicativo de relógio, sem criar alarme ou timer.
21. WHEN a Device_Action "consultar data e hora atuais" for solicitada, THE Device_Action_Executor SHALL retornar a data (dia, mês, ano e dia da semana) e a hora (hora e minuto) atuais no fuso horário configurado no dispositivo.

### Requisito 9: Parser de Intenções Offline

**User Story:** Como usuário, quero que comandos simples funcionem mesmo sem internet, para que eu possa abrir apps e criar alarmes em qualquer situação.

#### Critérios de Aceitação

1. WHILE o Assistant_Mode for `OFFLINE_EDGE`, WHEN um pedido do usuário for recebido, THE Offline_Intent_Parser SHALL analisar o texto do pedido antes de qualquer envio ao Local_Llm_Data_Source, sem diferenciar maiúsculas de minúsculas e aceitando o texto com ou sem acentuação.
2. WHEN o Offline_Intent_Parser identificar no pedido uma das Device_Actions suportadas definidas no Requisito 8, critério 1, THE Offline_Intent_Parser SHALL extrair o nome da Device_Action e os parâmetros presentes no texto (nome do app, horário, duração, contato, estado ligado/desligado), com o horário normalizado para hora e minuto no formato de 24 horas (00:00 a 23:59) e a duração normalizada em segundos.
3. WHEN o Offline_Intent_Parser identificar uma Device_Action com todos os parâmetros obrigatórios válidos, THE Hybrid_Assistant_Repository SHALL executar a ação pelo Device_Action_Executor uma única vez e compor a resposta falada a partir do resultado da execução, sem enviar o pedido ao Local_Llm_Data_Source.
4. WHEN o Offline_Intent_Parser não identificar nenhuma Device_Action suportada no pedido, THE Hybrid_Assistant_Repository SHALL enviar o texto original do pedido ao Local_Llm_Data_Source como conversa livre.
5. THE Offline_Intent_Parser SHALL reconhecer expressões numéricas de horário e duração em português do Brasil, incluindo formatos como "7 e meia" (07:30), "às 18h30" (18:30), "daqui a 10 minutos" (600 segundos a partir do momento do pedido) e "1 hora e 15" (4.500 segundos), aceitando horários de 00:00 a 23:59 e durações de 1 segundo a 24 horas.
6. THE Offline_Intent_Parser SHALL, para todo comando gerado por um gerador de frases modelo a partir de uma Device_Action suportada e de parâmetros conhecidos dentro dos limites do critério 5, extrair a mesma Device_Action e os mesmos parâmetros normalizados usados na geração (propriedade de ida e volta).
7. THE Offline_Intent_Parser SHALL concluir a análise de pedidos de até 500 caracteres em até 50 ms no dispositivo de referência, em pelo menos 95% de 1.000 execuções consecutivas.
8. IF o Offline_Intent_Parser identificar uma Device_Action, mas um parâmetro obrigatório estiver ausente ou fora dos limites do critério 5 (por exemplo, "às 25h"), THEN THE Hybrid_Assistant_Repository SHALL deixar de executar a ação e responder por voz com uma mensagem indicando qual parâmetro está ausente ou inválido.
9. IF o Device_Action_Executor falhar ao executar a Device_Action (por exemplo, app não instalado ou contato não encontrado), THEN THE Hybrid_Assistant_Repository SHALL responder por voz com uma mensagem indicando que a ação não foi realizada e o motivo, sem enviar o pedido ao Local_Llm_Data_Source.

### Requisito 10: Memória de Curto Prazo

**User Story:** Como usuário, quero que o AjudAI lembre do que acabamos de conversar, mesmo quando ele troca entre nuvem e modo local, para que eu não precise repetir o contexto.

#### Critérios de Aceitação

1. WHEN um pedido do usuário for enviado ou uma resposta do assistente for recebida por completo, THE Conversation_Memory SHALL persistir a mensagem com papel (usuário ou assistente), texto, data/hora (com precisão de milissegundos) e Assistant_Mode de origem, antes de a próxima mensagem ser aceita para inserção.
2. IF uma resposta do assistente terminar com erro, for cancelada pelo usuário ou tiver texto vazio, THEN THE Conversation_Memory SHALL não persistir essa resposta e SHALL manter inalteradas as mensagens já armazenadas.
3. WHEN a inserção de uma nova mensagem fizer o total armazenado passar de 10, THE Conversation_Memory SHALL remover as mensagens mais antigas até restarem exatamente as 10 mensagens mais recentes.
4. FOR ALL sequências de inserção de mensagens, a Conversation_Memory SHALL conter as min(N, 10) mensagens mais recentes em ordem cronológica, onde N é o total inserido (invariante).
5. WHEN o Hybrid_Assistant_Repository enviar um pedido, seja à nuvem ou ao modelo local, THE Hybrid_Assistant_Repository SHALL incluir como contexto as mensagens presentes na mesma Conversation_Memory, em ordem cronológica, independentemente do Assistant_Mode de origem de cada mensagem, incluindo todas as mensagens no pedido à nuvem e respeitando, no modelo local, o limite de contexto do Requisito 7, critério 7.
6. WHEN o AjudAI_App for reiniciado, THE Conversation_Memory SHALL restaurar as mensagens persistidas antes de o primeiro pedido da nova sessão ser enviado.
7. IF os dados persistidos da Conversation_Memory estiverem ilegíveis ou corrompidos na inicialização do AjudAI_App, THEN THE Conversation_Memory SHALL iniciar vazia, descartar os dados ilegíveis e permitir que o usuário converse normalmente, sem encerrar o AjudAI_App.
8. IF a gravação de uma mensagem falhar, THEN THE Conversation_Memory SHALL manter a mensagem disponível como contexto durante a sessão atual e o AjudAI_App SHALL continuar a responder ao usuário sem interromper a conversa.
9. WHEN o usuário acionar "limpar conversa", THE Conversation_Memory SHALL apagar todas as mensagens armazenadas, de modo que o próximo pedido seja enviado sem mensagens anteriores como contexto e que um reinício posterior do AjudAI_App não restaure nenhuma das mensagens apagadas.
10. FOR ALL mensagens persistidas, ler a mensagem após a gravação SHALL produzir papel, texto, data/hora e Assistant_Mode iguais aos gravados (propriedade de ida e volta).

### Requisito 11: Tela de Configuração da API Key

**User Story:** Como usuário, quero cadastrar e trocar minha API Key do Google AI Studio com segurança, para que o AjudAI possa usar a nuvem.

#### Critérios de Aceitação

1. THE Api_Key_Screen SHALL oferecer um campo de texto para inserir a API Key do Google AI Studio, aceitando no máximo 256 caracteres, e controles distintos para as ações "salvar", "testar conexão" e "remover".
2. WHILE existir uma API Key salva no Api_Key_Store, THE Api_Key_Screen SHALL exibir a chave mascarada, substituindo todos os caracteres por símbolos de máscara exceto no máximo os 4 últimos, e SHALL exibir a chave completa somente enquanto o usuário mantiver pressionado o controle de revelar, voltando a mascará-la imediatamente ao soltar o controle ou ao sair da tela.
3. WHEN o usuário acionar "salvar" com um valor válido, THE Api_Key_Store SHALL armazenar a chave criptografada com uma chave mantida no Android Keystore, substituindo qualquer chave salva antes, e THE Api_Key_Screen SHALL exibir em até 2 segundos uma confirmação de que a chave foi salva, junto com a nova chave mascarada.
4. WHEN o usuário acionar "testar conexão", THE Cloud_Llm_Data_Source SHALL enviar um pedido mínimo ao `gemini-2.5-flash` usando a chave digitada no campo ou, se o campo estiver vazio, a chave salva. THE Api_Key_Screen SHALL exibir em até 15 segundos o resultado: sucesso, ou uma das categorias de erro (chave inválida, limite de uso, sem rede, erro do servidor). Se não houver resposta em 15 segundos, a tela SHALL exibir a categoria "sem rede". O teste SHALL NOT alterar a chave salva no Api_Key_Store.
5. WHEN o usuário acionar "salvar", THE Api_Key_Screen SHALL remover os espaços em branco do início e do fim do valor digitado antes de validá-lo e armazená-lo.
6. IF o valor estiver vazio após a remoção dos espaços das extremidades ou passar de 256 caracteres, THEN THE Api_Key_Screen SHALL rejeitar o salvamento, exibir uma mensagem de validação que indique o motivo (vazio ou longo demais) e manter sem alteração a chave salva antes no Api_Key_Store.
7. WHEN o usuário acionar "remover" e confirmar a remoção em um diálogo de confirmação, THE Api_Key_Store SHALL apagar o valor criptografado armazenado, e THE Api_Key_Screen SHALL passar a mostrar o estado "nenhuma chave cadastrada". Se o usuário cancelar o diálogo, a chave salva SHALL permanecer sem alteração.
8. WHEN o usuário tocar no link de criação de chaves, THE Api_Key_Screen SHALL abrir a página de criação de chaves do Google AI Studio no navegador externo. IF nenhum aplicativo puder abrir o link, THEN THE Api_Key_Screen SHALL exibir uma mensagem indicando que não foi possível abrir a página.
9. IF o armazenamento falhar por erro do Android Keystore ou da criptografia, THEN THE Api_Key_Screen SHALL exibir uma mensagem de erro indicando que a chave não foi salva, e THE Api_Key_Store SHALL manter sem alteração a chave salva antes.
10. WHILE um teste de conexão estiver em andamento, THE Api_Key_Screen SHALL exibir um indicador de progresso e desabilitar os controles "salvar", "testar conexão" e "remover" até exibir o resultado.

### Requisito 12: Importação e Gerenciamento do Modelo Local

**User Story:** Como usuário, quero importar, ver e excluir o arquivo do modelo local, para que eu controle qual modelo o AjudAI usa offline e quanto espaço ele ocupa.

#### Critérios de Aceitação

1. WHEN o usuário acionar "importar modelo" na Model_Management_Screen, THE Model_Manager SHALL abrir o seletor de arquivos do Storage Access Framework (`ACTION_OPEN_DOCUMENT`) e, se o usuário fechar o seletor sem selecionar arquivo, manter a Model_Management_Screen sem alterações e sem exibir mensagem de erro.
2. WHEN o usuário selecionar um arquivo que passe nas verificações dos critérios 3, 4 e 5 e, para arquivos maiores que 1,2 GB, tenha o alerta de tamanho confirmado conforme o Requisito 15, critério 3, THE Model_Manager SHALL copiar o arquivo para o diretório interno do AjudAI_App em segundo plano, exibir o progresso da cópia em percentual inteiro de 0% a 100%, atualizado a cada aumento de pelo menos 1 ponto percentual ou a cada 1 segundo (o que ocorrer primeiro), e exibir um controle "cancelar" durante toda a cópia.
3. IF o arquivo selecionado não possuir extensão `.task` ou `.bin`, sem diferenciar maiúsculas de minúsculas, THEN THE Model_Manager SHALL rejeitar a importação antes de iniciar a cópia, sem criar nenhum arquivo no armazenamento interno, e exibir mensagem indicando formato inválido e as extensões aceitas.
4. IF o arquivo selecionado tiver tamanho maior que 1,5 GB (1.610.612.736 bytes), THEN THE Model_Manager SHALL rejeitar a importação antes de iniciar a cópia, sem criar nenhum arquivo no armazenamento interno, e exibir mensagem informando o limite de 1,5 GB, conforme o Requisito 15, critério 4.
5. IF o espaço livre no armazenamento interno for menor que o tamanho do arquivo mais 200 MB (209.715.200 bytes), THEN THE Model_Manager SHALL cancelar a importação antes da cópia, sem criar nenhum arquivo no armazenamento interno, e informar o espaço necessário em MB ou GB.
6. WHEN a cópia terminar, THE Model_Manager SHALL validar o arquivo realizando uma carga de teste pela MediaPipe LLM Inference API, com tempo limite de 120 segundos, exibir indicação de "validando" durante a carga e liberar a instância carregada logo após o término da carga de teste, com sucesso ou falha.
7. IF a validação falhar ou exceder o tempo limite de 120 segundos, THEN THE Model_Manager SHALL excluir o arquivo copiado, manter inalterados a lista de Local_Model_Files e o modelo ativo, e exibir mensagem com o motivo da falha (arquivo incompatível, arquivo corrompido ou tempo limite excedido).
8. IF o usuário acionar "cancelar" durante a cópia ou a cópia falhar, THEN THE Model_Manager SHALL interromper a cópia em até 2 segundos, excluir o arquivo parcial, manter inalterados a lista de Local_Model_Files e o modelo ativo, e exibir mensagem indicando importação cancelada ou falha na cópia.
9. THE Model_Management_Screen SHALL listar os Local_Model_Files importados com nome do arquivo, tamanho (em MB com zero casas decimais para arquivos menores que 1 GB, ou em GB com duas casas decimais para arquivos a partir de 1 GB), data de importação no formato dd/MM/aaaa e indicação visual do modelo ativo em no máximo um item da lista.
10. WHEN o usuário selecionar um Local_Model_File da lista como ativo, THE Model_Manager SHALL registrar o arquivo como ativo de forma persistente entre reinicializações do AjudAI_App, atualizar a indicação de modelo ativo na lista em até 1 segundo, e THE Local_Llm_Data_Source SHALL descarregar o modelo carregado anteriormente.
11. WHEN o usuário confirmar a exclusão de um Local_Model_File no diálogo de confirmação exibido ao acionar "excluir", THE Model_Manager SHALL descarregar o modelo se estiver em uso, apagar o arquivo do armazenamento interno, remover o item da lista e, se o arquivo excluído era o ativo, deixar o AjudAI_App sem modelo ativo; se o usuário recusar no diálogo, THE Model_Manager SHALL manter o arquivo e a lista inalterados.
12. THE Model_Management_Screen SHALL exibir o espaço total ocupado pelos Local_Model_Files, no mesmo formato de tamanho do critério 9, atualizado em até 1 segundo após cada importação concluída ou exclusão.
13. THE Model_Management_Screen SHALL oferecer o controle de ativação e desativação do Forced_Offline_Mode, refletindo o estado atual do Forced_Offline_Mode ao abrir a tela.
14. WHEN a validação de um arquivo importado for concluída com sucesso, THE Model_Manager SHALL adicionar o arquivo à lista de Local_Model_Files em até 1 segundo e exibir mensagem de importação concluída.
15. WHILE uma importação estiver em andamento (cópia ou validação), THE Model_Management_Screen SHALL desabilitar o controle "importar modelo", de modo que no máximo uma importação ocorra por vez.
16. IF não houver nenhum Local_Model_File importado, THEN THE Model_Management_Screen SHALL exibir uma mensagem de lista vazia com o controle "importar modelo" e exibir o espaço total ocupado como 0 MB.

### Requisito 13: Interface do Assistente

**User Story:** Como usuário, quero uma tela escura, minimalista e futurista que mostre claramente o que o AjudAI está fazendo, para que eu saiba quando ele está ouvindo, pensando ou falando.

#### Critérios de Aceitação

1. THE AjudAI_App SHALL implementar a interface com Jetpack Compose e Material 3, aplicando o tema escuro na primeira execução e sempre que nenhuma preferência de tema tiver sido salva pelo usuário, independentemente da configuração de tema do sistema.
2. THE Assistant_Screen SHALL exibir o State_Indicator em exatamente um dos cinco estados (ocioso, ouvindo, processando, carregando modelo local e falando) a cada instante, com uma animação pulsante própria por estado, que difere das animações dos outros estados em pelo menos um atributo observável (cor, ritmo de pulsação ou forma), e com um rótulo de texto que nomeia o estado atual.
3. WHEN o estado do assistente mudar, THE State_Indicator SHALL exibir a animação e o rótulo correspondentes ao novo estado em até 300 milissegundos após a mudança.
4. THE State_Indicator SHALL exibir o Assistant_Mode ativo (`ONLINE_CLOUD` ou `OFFLINE_EDGE`) com uma cor e um rótulo de texto exclusivos de cada modo, e WHEN o Assistant_Mode mudar, THE State_Indicator SHALL atualizar a cor e o rótulo do modo em até 300 milissegundos, conforme o Requisito 6, critério 7.
5. THE Assistant_Screen SHALL exibir as mensagens da Conversation_Memory em ordem cronológica, com a mensagem mais antiga no topo e a mais recente na base, identificando visualmente cada mensagem como do usuário ou do assistente e rotulando as mensagens do assistente com o Assistant_Name atual.
6. WHEN uma nova mensagem for adicionada à Conversation_Memory, THE Assistant_Screen SHALL exibi-la em até 1 segundo e rolar a lista até a mensagem mais recente; IF a Conversation_Memory estiver vazia, THEN THE Assistant_Screen SHALL exibir um estado vazio com texto que indica que ainda não há mensagens.
7. THE Assistant_Screen SHALL oferecer controles visíveis, alcançáveis com no máximo 2 toques a partir da Assistant_Screen, para abrir a Api_Key_Screen, a Model_Management_Screen e as configurações de voz e palavra de ativação; WHEN o usuário sair de qualquer uma dessas telas pelo botão voltar, THE AjudAI_App SHALL retornar à Assistant_Screen preservando as mensagens exibidas.
8. THE AjudAI_App SHALL fornecer descrições de acessibilidade (`contentDescription`) não vazias para o State_Indicator e para todos os controles interativos, e a descrição do State_Indicator SHALL informar o estado atual e o Assistant_Mode ativo e ser atualizada a cada mudança de estado ou de modo.
9. WHILE a configuração de redução de animações do sistema estiver ativa, THE State_Indicator SHALL deixar de exibir qualquer animação pulsante e SHALL indicar o estado atual e o Assistant_Mode apenas por cor estática e rótulo de texto; WHEN essa configuração for desativada, THE State_Indicator SHALL retomar a animação pulsante sem reiniciar o AjudAI_App.

### Requisito 14: Permissões

**User Story:** Como usuário, quero entender e controlar as permissões que o AjudAI pede, para que eu conceda apenas o necessário para cada recurso.

#### Critérios de Aceitação

1. WHEN o usuário acionar um recurso que depende de permissão de runtime e essa permissão ainda não estiver concedida, THE Permission_Manager SHALL solicitar somente a permissão daquele recurso: `RECORD_AUDIO` para voz, `CALL_PHONE` para ligação direta, `READ_CONTACTS` para resolver contatos e `POST_NOTIFICATIONS` (somente em Android 13 ou superior) para a notificação do serviço de escuta. O Permission_Manager não deve solicitar nenhuma permissão na abertura do aplicativo nem solicitar mais de uma permissão no mesmo pedido.
2. WHEN o Permission_Manager for solicitar uma permissão, THE AjudAI_App SHALL exibir, antes da caixa de diálogo do sistema, uma explicação de no máximo 200 caracteres com o nome do recurso, o motivo do pedido e duas opções: continuar ou agora não. A caixa de diálogo do sistema só deve aparecer se o usuário escolher continuar. Se o usuário escolher agora não, o recurso não deve ser executado e nenhuma caixa de diálogo do sistema deve aparecer.
3. IF o usuário negar `RECORD_AUDIO`, THEN THE AjudAI_App SHALL manter a entrada de texto habilitada, mostrar o controle de voz como desabilitado e exibir na tela principal uma mensagem informando que a voz está desabilitada por falta de permissão. A mensagem deve continuar visível até a permissão ser concedida.
4. IF o usuário negar uma permissão de forma permanente (ou seja, o sistema não mostra mais a caixa de diálogo de permissão para ela), THEN THE AjudAI_App SHALL, sempre que o recurso correspondente for acionado, exibir uma mensagem indicando qual permissão está negada e um atalho que abre a tela de configurações do AjudAI_App no sistema, em vez de tentar solicitar a permissão de novo.
5. THE AjudAI_App SHALL declarar no manifesto as permissões normais `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE` e `FOREGROUND_SERVICE_MICROPHONE` (esta última exigida pelo serviço em primeiro plano do Requisito 3, critério 4), as permissões de runtime listadas no critério 1 e as declarações `<queries>` para listar aplicativos com launcher e resolver Intents de reconhecimento de fala, TTS e WhatsApp. O manifesto não deve declarar nenhuma outra permissão perigosa além dessas.
6. THE Device_Action_Executor SHALL controlar a lanterna via `CameraManager.setTorchMode` sem solicitar nem declarar a permissão `CAMERA`.
7. IF o usuário negar `CALL_PHONE`, THEN THE AjudAI_App SHALL abrir o discador do sistema com o número já preenchido, sem iniciar a chamada, e informar que a ligação direta está desabilitada por falta de permissão.
8. IF o usuário negar `READ_CONTACTS`, THEN THE AjudAI_App SHALL informar que não é possível localizar contatos pelo nome e continuar aceitando comandos que informem o número de telefone diretamente.
9. WHEN o AjudAI_App voltar ao primeiro plano, THE Permission_Manager SHALL verificar de novo o estado de cada permissão de runtime listada no critério 1 e atualizar a disponibilidade dos recursos correspondentes, incluindo permissões concedidas ou revogadas nas configurações do sistema, sem exigir que o aplicativo seja reiniciado.

### Requisito 15: Desempenho e Uso de Memória

**User Story:** Como usuário de um Galaxy S20 FE, quero que o AjudAI seja rápido e não trave o celular, para que eu possa usá-lo no dia a dia.

#### Critérios de Aceitação

1. WHILE um Local_Model_File de até 1,2 GB estiver carregado, THE AjudAI_App SHALL manter o uso de memória do processo (PSS), medido a cada 5 segundos durante uma sessão de 10 minutos que inclua inferência local contínua, abaixo de 1,5 GB em todas as medições no dispositivo de referência (Samsung Galaxy S20 FE, Snapdragon 865, 6 GB de RAM).
2. WHEN o usuário selecionar um Local_Model_File quantizado com tamanho menor ou igual a 1,2 GB, THE Model_Manager SHALL aceitar o arquivo sem exibir alerta de tamanho.
3. WHEN o usuário selecionar um Local_Model_File quantizado com tamanho maior que 1,2 GB e menor ou igual a 1,5 GB, THE Model_Manager SHALL exibir um alerta indicando que o arquivo excede o tamanho recomendado e pode degradar o desempenho, e SHALL aceitar o arquivo somente após o usuário confirmar o alerta.
4. IF o usuário selecionar um Local_Model_File com tamanho maior que 1,5 GB (1.610.612.736 bytes), THEN THE Model_Manager SHALL rejeitar o arquivo sem iniciar a cópia, exibir uma mensagem de erro indicando que o tamanho máximo de 1,5 GB foi excedido e manter inalterado o Local_Model_File configurado anteriormente, conforme o Requisito 12, critério 4.
5. WHEN o modo nuvem estiver ativo e o dispositivo estiver conectado a uma rede com latência de ida e volta ao serviço de nuvem menor ou igual a 300 ms e sem erros de conexão, THE AjudAI_App SHALL iniciar a fala da resposta em até 3 segundos após o fim do reconhecimento de fala no percentil 90, medido sobre no mínimo 20 interações consecutivas.
6. WHEN o modo local estiver ativo com o modelo já carregado e o usuário enviar um prompt de até 512 tokens, THE Local_Llm_Data_Source SHALL produzir o primeiro token em até 3 segundos, contados a partir do envio do prompt, no percentil 90 medido sobre no mínimo 20 interações no dispositivo de referência.
7. WHEN o Local_Model_File de até 1,2 GB for carregado pela primeira vez na sessão, THE Local_Llm_Data_Source SHALL concluir a carga em até 10 segundos, contados do início da carga até o modelo estar pronto para receber o primeiro prompt, no dispositivo de referência.
8. IF a carga do Local_Model_File falhar ou não for concluída em até 30 segundos, THEN THE Local_Llm_Data_Source SHALL interromper a carga, liberar a memória alocada para o modelo, e THE AjudAI_App SHALL exibir uma mensagem de erro indicando a falha na carga do modelo, mantendo a Assistant_Screen operável.
9. THE AjudAI_App SHALL executar chamadas de rede, acesso ao banco de dados, cópia de arquivos e inferência local fora da thread principal, usando Coroutines.
10. WHILE houver inferência local, cópia de Local_Model_File ou chamada à nuvem em andamento, THE AjudAI_App SHALL renderizar a Assistant_Screen sem nenhum quadro congelado com duração acima de 700 ms.
11. THE AjudAI_App SHALL ter `minSdk` 29 (Android 10) e `targetSdk` igual à versão estável mais recente do Android exigida ou suportada pelo Google Play na data de início da implementação.

### Requisito 16: Segurança e Privacidade

**User Story:** Como usuário, quero que minha chave e minhas conversas fiquem protegidas, para que meus dados não sejam expostos.

#### Critérios de Aceitação

1. THE Api_Key_Store SHALL armazenar a API Key exclusivamente em forma criptografada (AES-256-GCM com chave do Android Keystore), de modo que nenhum arquivo, preferência ou banco de dados do AjudAI_App contenha a API Key em texto puro.
2. WHERE o build for de release, THE AjudAI_App SHALL registrar logs sem a API Key (inteira ou parcial), sem o texto das mensagens do usuário, sem o texto das respostas do modelo e sem números de telefone.
3. THE AjudAI_App SHALL excluir o Api_Key_Store e a Conversation_Memory do backup automático do Android e da transferência entre dispositivos (`android:allowBackup` e regras de `dataExtractionRules`), de modo que uma restauração em outro dispositivo não traga a API Key nem o histórico de conversas.
4. THE AjudAI_App SHALL comunicar-se com a API do Gemini somente via HTTPS e SHALL rejeitar qualquer requisição à API do Gemini por HTTP sem criptografia.
5. IF a conexão HTTPS com a API do Gemini falhar por certificado inválido ou erro de handshake, THEN THE AjudAI_App SHALL abortar a requisição à nuvem sem tentar fallback para HTTP, exibir uma mensagem de erro indicando falha de conexão segura e manter a mensagem do usuário na Conversation_Memory; a falha SHALL ser tratada como Fallback_Trigger (`IOException`), de modo que o pedido seja respondido pelo Local_Llm_Data_Source conforme o Requisito 6, critério 4.
6. WHILE o Assistant_Mode for `OFFLINE_EDGE`, THE AjudAI_App SHALL processar pedidos e respostas inteiramente no dispositivo, sem transmissão de dados da conversa (texto do usuário, texto das respostas ou áudio) pela rede.
7. WHEN o AjudAI_App for aberto pela primeira vez após a instalação, THE AjudAI_App SHALL exibir, antes de permitir a ativação do modo `ONLINE_CLOUD`, um aviso informando que nesse modo o texto das conversas é enviado ao Google AI Studio e que o free tier pode usar os dados para melhoria de produtos do Google, com uma opção explícita de aceite.
8. IF o usuário não aceitar o aviso de privacidade do modo `ONLINE_CLOUD`, THEN THE AjudAI_App SHALL manter o modo `ONLINE_CLOUD` indisponível, não enviar nenhum dado da conversa à rede e exibir o aviso novamente na próxima tentativa de ativar o modo `ONLINE_CLOUD`.
9. THE AjudAI_App SHALL obter a API Key somente a partir da entrada do usuário, sem nenhuma chave fixa no código-fonte, nos recursos ou no `BuildConfig`.
10. IF o Api_Key_Store não conseguir descriptografar a API Key armazenada (chave do Android Keystore ausente, invalidada ou dados corrompidos), THEN THE Api_Key_Store SHALL apagar o valor armazenado, e THE AjudAI_App SHALL exibir uma mensagem indicando que a API Key precisa ser informada novamente e manter o modo `ONLINE_CLOUD` indisponível até que uma nova API Key seja salva.
11. WHEN uma Device_Action de ligação for solicitada pelo modelo na nuvem ou local, THE Device_Action_Executor SHALL apresentar o nome do contato ou o número de destino e pedir confirmação falada ou por toque antes de iniciar a chamada com `Intent.ACTION_CALL`.
12. IF o usuário recusar a confirmação da ligação ou não responder em até 10 segundos, THEN THE Device_Action_Executor SHALL cancelar a Device_Action sem iniciar a chamada e informar ao usuário, por voz e na tela, que a ligação foi cancelada.

### Requisito 17: Configuração do Projeto e Arquitetura

**User Story:** Como desenvolvedor, quero uma base de projeto organizada e testável, para que eu possa evoluir o AjudAI com segurança.

#### Critérios de Aceitação

1. THE AjudAI_App SHALL ser compilado com Kotlin na versão 2.0.0 ou superior e com Gradle usando um Version Catalog (`libs.versions.toml`) como fonte única das versões de dependências e plugins, sem números de versão declarados diretamente nos scripts de build dos módulos, e SHALL declarar `br.com.ademar.guri` como pacote base (namespace e applicationId) de todas as classes de produção.
2. THE AjudAI_App SHALL organizar o código em três camadas: apresentação (MVVM com ViewModels e Compose), domínio (casos de uso e interfaces de repositório) e dados (fontes de dados e implementações de repositório). A camada de apresentação SHALL depender apenas da camada de domínio, exceto pelos módulos de injeção de dependências, a camada de dados SHALL depender apenas da camada de domínio, e a camada de domínio SHALL ter zero imports de pacotes `android.*`, `androidx.*` ou de classes das camadas de apresentação e de dados.
3. THE AjudAI_App SHALL prover por injeção de dependências, usando exatamente um framework (Hilt ou Koin, com a escolha registrada no documento de Design), todos os ViewModels, casos de uso, repositórios e fontes de dados, sem que essas classes instanciem diretamente suas próprias dependências.
4. THE Hybrid_Assistant_Repository SHALL receber pelo construtor o Cloud_Llm_Data_Source, o Local_Llm_Data_Source, o Connectivity_Monitor e a Conversation_Memory, cada um tipado como interface ou classe abstrata, de modo que um teste unitário na JVM possa instanciar o Hybrid_Assistant_Repository com implementações simuladas dos quatro componentes sem dispositivo, emulador ou Robolectric.
5. THE AjudAI_App SHALL expor cada estado de tela e o estado de voz dos ViewModels como `StateFlow` ou `Flow` somente leitura, coletados pelos componentes Compose, sem expor tipos mutáveis (`MutableStateFlow` ou equivalentes) fora do ViewModel que os mantém.
6. WHEN o comando de testes unitários do Gradle é executado em um checkout limpo do projeto, THE AjudAI_App SHALL compilar e concluir a execução com zero falhas, incluindo ao menos um teste unitário para cada caso de uso da camada de domínio e para o Hybrid_Assistant_Repository.
7. THE AjudAI_App SHALL exibir "AjudAI" como nome do aplicativo no launcher, nas notificações e nos títulos de tela que nomeiam o aplicativo, independentemente do Assistant_Name escolhido pelo usuário, e SHALL manter `br.com.ademar.guri` como pacote base, namespace e applicationId.

### Requisito 18: Nome, Estilo de Fala e Frase de Ativação Configuráveis

**User Story:** Como usuário, quero dar um nome ao assistente, escolher o jeito como ele fala e decidir por qual frase eu o chamo, usando uma frase padrão ou escrita por mim, para que o assistente tenha a personalidade que eu prefiro.

#### Style_Table

| Speech_Style | Rótulo exibido | Origem | Jeito de falar | Expressões típicas (exemplos para o modelo) | Default_Wake_Phrases | Voz | Ritmo e tom (referência para o Design) |
|---|---|---|---|---|---|---|---|
| `GAUCHO` | Gaúcho | Porto Alegre - RS - Brasil | Trata o usuário por "tu", tom parceiro e direto | bah, tchê, tri, barbaridade, capaz | "Ei, {nome}", "Fala, {nome}" | Masculina | Velocidade normal, tom normal |
| `PAULISTA` | Paulista | São Paulo - SP - Brasil | Trata o usuário por "você", tom ágil e objetivo | mano, meu, da hora, firmeza, suave | "Ei, {nome}", "E aí, {nome}" | Masculina | Um pouco mais rápida, tom normal |
| `CARIOCA` | Carioca | Rio de Janeiro - RJ - Brasil | Tom descontraído e animado | mermão, caraca, sinistro, maneiro, partiu | "Ei, {nome}", "Qual é, {nome}" | Masculina | Mais rápida, tom um pouco mais alto |
| `BAIANO` | Baiano | Salvador - BA - Brasil | Tom calmo, acolhedor e bem-humorado | oxe, massa, barril, véi, arretado | "Ei, {nome}", "Ô, {nome}" | Masculina | Mais calma, tom normal |
| `MINEIRO` | Mineiro | Belo Horizonte - MG - Brasil | Tom tranquilo e caseiro, usa "cê" | uai, trem, sô, nó, demais da conta | "Ei, {nome}", "Uai, {nome}" | Masculina | A mais lenta, tom normal |
| `MORDOMO` | Mordomo | Mordomo de assistente de ficção (homem) | Formal, cortês e preciso, com ironia leve e discreta, sem gírias | pois não, certamente, às suas ordens | "Ei, {nome}", "Com licença, {nome}" | Masculina | Pausada, tom mais grave |
| `GOVERNANTA` | Governanta | Assistente de voz doméstica (mulher) | Neutra, educada, clara e direta, sem gírias | claro, pronto, certo | "Ei, {nome}", "Olá, {nome}" | Feminina | Velocidade normal, tom normal |

Em todas as Default_Wake_Phrases, `{nome}` é substituído pelo Assistant_Name atual.

#### Critérios de Aceitação

1. THE Voice_Settings_Screen SHALL oferecer, além das opções de palavra de ativação e escuta em segundo plano do Requisito 3: (a) um campo de texto para o Assistant_Name; (b) um seletor com exatamente os 7 Speech_Styles da Style_Table, cada um exibido com o rótulo e a origem; (c) uma escolha entre os Wake_Phrase_Modes "Usar frase padrão do estilo" (`PADRAO`) e "Escrever minha frase" (`PERSONALIZADA`); (d) um campo de texto para a Custom_Wake_Phrase, visível somente quando `PERSONALIZADA` estiver selecionado; e (e) a lista das Active_Wake_Phrases resultantes da seleção atual.
2. WHEN o AjudAI_App for executado pela primeira vez, THE AjudAI_App SHALL usar o Assistant_Name "AjudAI", o Speech_Style `GAUCHO`, o Wake_Phrase_Mode `PADRAO` e nenhuma Custom_Wake_Phrase.
3. WHEN o usuário salvar o Assistant_Name, o Speech_Style, o Wake_Phrase_Mode ou a Custom_Wake_Phrase, THE AjudAI_App SHALL persistir o valor de forma que ele seja preservado após o fechamento e a reabertura do AjudAI_App, e THE Voice_Settings_Screen SHALL exibir em até 1 segundo a confirmação do salvamento.
4. IF um valor persistido do Speech_Style ou do Wake_Phrase_Mode não corresponder a nenhum dos valores definidos, ou os dados de configuração estiverem ilegíveis, THEN THE AjudAI_App SHALL usar o valor padrão do critério 2 para o item afetado, sem encerrar o AjudAI_App.
5. WHEN o usuário salvar um Assistant_Name, THE Voice_Settings_Screen SHALL remover os espaços do início e do fim, reduzir espaços consecutivos a um único espaço e aceitar o valor somente se ele tiver de 2 a 20 caracteres, no máximo 2 palavras e apenas letras (com ou sem acento) e espaços; IF o valor for inválido, THEN THE Voice_Settings_Screen SHALL exibir uma mensagem de validação que indique o motivo e SHALL manter o Assistant_Name salvo antes.
6. WHEN o usuário salvar uma Custom_Wake_Phrase, THE Voice_Settings_Screen SHALL remover os espaços do início e do fim, reduzir espaços consecutivos a um único espaço e aceitar o valor somente se ele tiver de 4 a 40 caracteres, de 1 a 4 palavras, apenas letras (com ou sem acento), espaços e vírgulas, e pelo menos uma palavra com 4 letras ou mais; IF o valor for inválido, THEN THE Voice_Settings_Screen SHALL exibir uma mensagem de validação que indique o motivo e SHALL manter a Custom_Wake_Phrase e o Wake_Phrase_Mode salvos antes.
7. IF o usuário selecionar o Wake_Phrase_Mode `PERSONALIZADA` sem uma Custom_Wake_Phrase válida salva, THEN THE Voice_Settings_Screen SHALL manter o Wake_Phrase_Mode salvo antes e SHALL indicar que é preciso escrever uma frase válida.
8. WHILE o Wake_Phrase_Mode for `PADRAO`, THE AjudAI_App SHALL usar como Active_Wake_Phrases exatamente as Default_Wake_Phrases do Speech_Style ativo na Style_Table, com `{nome}` substituído pelo Assistant_Name atual; WHILE o Wake_Phrase_Mode for `PERSONALIZADA`, THE AjudAI_App SHALL usar como Active_Wake_Phrases somente a Custom_Wake_Phrase.
9. WHEN o usuário alterar o Assistant_Name com o Wake_Phrase_Mode `PERSONALIZADA`, THE AjudAI_App SHALL manter a Custom_Wake_Phrase sem alteração.
10. WHEN o usuário selecionar um Speech_Style, THE AjudAI_App SHALL aplicar o novo estilo ao Persona_Prompt (Requisito 1, critério 10), ao Voice_Profile (Requisito 4, critério 11), às Fixed_Replies (critério 11) e às Active_Wake_Phrases (Requisito 3, critério 12), sem exigir reinício do AjudAI_App.
11. THE Hybrid_Assistant_Repository SHALL usar, para o Fallback_Notice e para as respostas fixas do Requisito 6, critérios 13 e 14, uma versão escrita no jeito do Speech_Style ativo; cada versão de um estilo regional SHALL conter no máximo 1 expressão típica do próprio estilo e nenhuma expressão típica de outro estilo, e as versões de `MORDOMO` e `GOVERNANTA` SHALL NOT conter gírias nem expressões regionais.
12. THE Hybrid_Assistant_Repository SHALL usar, para as demais Fixed_Replies (Requisito 5, critério 9, Requisito 7, critério 11, e erro inesperado de roteamento), um texto em português neutro, sem gírias nem expressões regionais, igual para todos os Speech_Styles.
13. WHEN o Local_Llm_Data_Source montar o histórico da conversa no pedido local, THE Local_Llm_Data_Source SHALL identificar as mensagens do assistente pelo Assistant_Name atual, inclusive as mensagens gravadas antes de uma troca de nome.
14. FOR ALL Assistant_Names válidos pelo critério 5 e todos os Speech_Styles, cada Default_Wake_Phrase SHALL conter o Assistant_Name, e o Wake_Word_Detector SHALL reconhecer o texto de cada Active_Wake_Phrase quando ele for recebido como transcrição, em minúsculas, sem acentos e sem pontuação (propriedade de ida e volta testável sem dispositivo).
15. FOR ALL pares de Speech_Styles diferentes, os trechos de estilo do Persona_Prompt SHALL ser diferentes entre si, e FOR ALL Speech_Styles, o trecho comum do Persona_Prompt SHALL ser idêntico caractere a caractere (Requisito 1, critério 9).
