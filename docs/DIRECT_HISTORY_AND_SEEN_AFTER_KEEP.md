# Direct: substituição instantânea, "visto após guardar" e histórico local

Data: 2026-11-28. Base: Instagram 454 e o código desta branch.

## 1. Substituição da bolha sem atraso (feito)

### Causa do atraso

Cada bind de linha fazia, depois do primeiro frame nativo:

1. `View.post` (um frame de atraso fixo);
2. uma chamada `ContentResolver.call` entre processos (Instagram → módulo), numa fila de uma thread só;
3. no módulo, a geração da miniatura a partir do arquivo inteiro (`ThumbnailUtils`, caro para vídeo), a cada chamada;
4. compressão JPEG, transporte e nova decodificação no Instagram.

Nada era guardado em memória. Rolar a conversa, reciclar uma linha ou reabrir a conversa repetia tudo. O "às vezes instantâneo" era só a fila vazia e o módulo já aquecido.

### O que mudou

| Ponto | Antes | Agora |
|---|---|---|
| Momento da aplicação | Um frame depois do bind | No próprio bind, quando a miniatura está em memória |
| Miniaturas no Instagram | Nenhum cache | `InlineCopyCache`: LRU por mensagem, até 24 MB (≤ 1/16 do heap) |
| Miniaturas no módulo | Regeneradas a cada chamada | LRU de 8 MB dos JPEG por SHA-256 do conteúdo |
| Saber quais bolhas têm cópia | Uma consulta por bolha, depois do frame | `inline_index`: uma consulta por conversa (`MediaLibrary.inlineIndex`) |
| Primeira abertura da conversa | A pílula aparecia e depois era trocada | Espera de no máximo 60 ms pelo índice, uma vez por conversa e processo; bolha com cópia conhecida vira um espaço neutro já no primeiro frame e recebe a foto quando a miniatura chega |
| Pré-carga | Nenhuma | As 24 mensagens mais novas com cópia são decodificadas assim que o índice chega |

Garantias mantidas:

- O índice é só uma dica. O que a linha mostra vem da busca exata do módulo para aquela mensagem e direção. Dica errada é corrigida por essa busca: o espaço neutro sai e a bolha nativa volta.
- A reabertura da conversa (nova geração em `CurrentConversation`) recarrega o índice e descarta da memória as cópias que foram para a lixeira ou se perderam.
- Miniatura em memória não é autorização permanente: a cada abertura da conversa o módulo confirma a cópia de cada bolha exibida a partir do cache, e a cópia que saiu (lixeira, perda) é retirada da bolha.
- Espaço neutro nunca fica preso: se a busca for recusada (fila cheia) ou falhar, a bolha nativa volta.
- Restauração compare-and-restore inalterada. Bitmaps compartilhados não são mais reciclados manualmente (o GC libera).

Limites conhecidos:

- Primeira abertura com o processo do módulo frio: o índice pode passar dos 60 ms. Nesse caso o comportamento volta ao anterior só nessa abertura (registro `inline_index result=late`).
- O espaço neutro usa proporção quadrada até a miniatura chegar. Se a foto for vertical, a altura muda uma vez.
- Cópia guardada depois que a conversa foi aberta não está no índice. A busca por bolha continua e aplica quando encontra (comportamento anterior).

Testes: `InlineIndexTest` (2, JVM). As 97 classes de teste da biblioteca passam. A parte Android foi verificada por compilação contra a API 34; não houve teste em aparelho nesta rodada.

## 2. Mandar "visto" depois de guardar (desenhado, não implementado)

### Pedido

Opção nas configurações, ligada por padrão e desligável a qualquer momento: quando uma visualização única recebida está guardada na biblioteca **e** a bolha já foi substituída pela cópia, mandar ao remetente o "visto" daquela mensagem. Desligada, o comportamento atual continua (nada é enviado com Visualização única ilimitada).

### Gatilho proposto

O único ponto que prova as duas condições ao mesmo tempo já existe: `DirectInlinePreview` com `result=applied` e miniatura real (não o espaço neutro), linha efêmera, `from_me=false`. A miniatura só existe se o módulo tem a cópia disponível para aquela mensagem exata, então o "visto" nunca sai antes da cópia estar salva.

Regras:

- Uma vez por mensagem, registrada de forma persistente (não reenviar ao reabrir).
- Só modo original `once` ou `replayable` (via `GhostPermanentViewHook.originalMode`). Mídia permanente não tem "visto" visual.
- Lista branca de recibos de leitura continua valendo; a opção não envia "visto" de mensagens normais.
- `IGNetworkInterceptor` bloqueia hoje `/direct_v2/visual_threads/.../item_seen/` com "Ocultar visualização única aberta". O envio próprio precisa de liberação pontual por item, não de desligar o bloqueio.

### Bloqueio

O envio tem de passar pelo reporter do Instagram que `GhostViewOnceHook` já intercepta (método `void` de 3 parâmetros que usa `direct_v2/visual_threads/%s/item_seen/` e `raven_media`). Para chamá-lo com segurança é preciso saber o que são os 3 parâmetros em 454 e se ele exige o modelo da mensagem ou só ids. Isso exige descompilar a classe no corpus `apk-454-corpus`. Nesta sessão a execução do descompilador foi negada pelo controle de permissões. Sem essa leitura, qualquer implementação seria tentativa às cegas contra o servidor, numa ação irreversível (o remetente recebe "aberto").

Alternativa descartada: guardar os argumentos da chamada que o Instagram faz ao abrir a mídia e reproduzi-los depois (o mesmo padrão de `GhostDMSeenHook.sendHeldBackSeen`). Com Visualização única ilimitada ligada, o `view_mode` vira `permanent` e o Instagram provavelmente nem chama o reporter, então não haveria argumentos para reproduzir. Isso também precisa ser confirmado no código.

### Hipótese a validar

"Notificação duplicada porque a mídia continua não vista" é plausível, mas não está demonstrado. Antes de ligar a opção por padrão, vale confirmar num teste controlado que, depois do "visto", as notificações repetidas param.

## 3. Histórico local completo da conversa (análise de viabilidade)

### Situação de partida

- O Instagram **já** tem um cache local, `direct.db` (versão 15), com o JSON de cada mensagem (`X.01hN`). É parcial: guarda o que o cliente buscou e o Instagram poda. A paginação é do cliente buscando páginas antigas no servidor quando o cache não as tem.
- O módulo já intercepta a construção de **toda** linha do Direct (`X.01Fo`, em `DirectLiveCapture`) e já serializa o modelo com o serializador do próprio Instagram. Hoje descarta tudo que não é mídia.
- Mídia, inclusive visualização única, já fica offline na biblioteca.

Diferença de base em relação ao WhatsApp: o WhatsApp guarda todas as mensagens localmente por desenho (`msgstore.db`); o mod de WhatsApp lê ou copia algo que já está completo no aparelho. O Instagram é servidor-primeiro. Paridade exige construir o arquivo completo nós mesmos, e ele só se completa com o que o aparelho chegou a receber.

### Opções

| Opção | O que é | Viabilidade | Risco | Esforço |
|---|---|---|---|---|
| A. Espelho + visualizador próprio | Tabela própria (conta, conversa, `item_id`, tipo, remetente, timestamp, JSON, estado de unsend/edição/reação) alimentada pela captura existente. Tela do módulo que abre a conversa inteira de uma vez, com mídia da biblioteca | Alta | Baixo: só a captura depende de nomes ofuscados, e já é mantida | Médio |
| B. Injetar o espelho na tela do Instagram | Entregar ao adaptador da conversa todas as mensagens do espelho e pular a paginação | Baixa | Alto: modelos ofuscados mudam a cada versão; conflito com a sincronização incremental do servidor (duplicatas, ordem, reações, unsend, estado de visto); o Instagram pode refazer o adaptador a partir do servidor | Alto, recorrente a cada atualização |
| C. Escrever no `direct.db` do Instagram | Repovoar o cache nativo com mensagens antigas do espelho | Muito baixa | Muito alto: corromper o banco do Instagram, versão de esquema muda, poda apaga | Alto |

### Recomendação

Fazer A em fases; não fazer C; só considerar B depois de A estável e com evidência de aparelho.

1. **Espelho de mensagens.** Ampliar `DirectLiveCapture` para todos os tipos (texto, link, mídia, áudio, reações, compartilhamentos), com chave por `item_id` e atualizações idempotentes (edição, unsend, reação). Banco no processo do módulo, oferta por IPC em lotes como a da mídia. Integra com `KeepUnsentMessagesHook` e `EditHistoryHook`.
2. **Visualizador próprio.** Conversa inteira carregada do espelho, sem rede, mídia pela biblioteca. `ChatExportHook` já sabe renderizar conversa em HTML e serve de ponto de partida.
3. **Preenchimento do passado.** O espelho só conhece o que o aparelho recebeu depois de instalado. Para o histórico antigo, o usuário rola a conversa até o início uma vez (as páginas passam pela captura). Disparar a busca de páginas automaticamente é possível, mas mexe com limites do servidor e entra na mesma categoria de ação em massa da decisão 1 do handoff.

Estimativa de espaço: JSON de mensagem de texto ~0,5–1,5 KB; 100 mil mensagens ≈ 50–150 MB sem compressão. Guardar campos extraídos e o JSON comprimido reduz em várias vezes.

O que não se consegue sem B: abrir a conversa **dentro** da tela do Instagram sem paginação. A experiência offline completa fica na tela do módulo, a partir de um botão no cabeçalho da conversa (já existe `ThreadHeaderMenu`).

## 4. Respostas do corpus 454 (2026-11-28, sessão local)

Fonte: `apk-454-corpus`, jadx 1.5.7 por dex. Correção ao roteiro: o reporter está em `classes.dex`
(`X.05hc`), não em `classes12.dex`. As interfaces da fila (`0ZAc`, `0ZbD`, `0NFR`) estão em `classes12`.

### 4.1 O reporter não é uma chamada direta: é o processador de uma mutação persistente

`X.04zk` (registro de mutações) liga cada tipo a um processador:

```java
new C05AF(C05hb.A00, new C05AA(C05hc.A01), new C05AA(c05gs), "send_visual_item_seen_marker");        // raven
new C05AF(C05hf.A00, new C05AA(C05hg.A01), new C05AA(c05gs), "send_voice_item_seen_marker");         // voz
new C05AF(C05hj.A00, new C05AA(C05hk.A01), new C05AA(c05gs), "send_permanent_media_item_seen_marker");
```

`X.05hc.H1k(X.02qt, X.0ZbD, X.0B0Y)` (o método que `GhostViewOnceHook` intercepta):

- `02qt`: saco de telemetria da tentativa (`HAS_MQTT_TIMEOUT_FAILURE`). Não é a sessão.
- `0ZbD`: callback de conclusão criado pelo despachante (`X.0955`, sucesso `0BQ8` / falha `0BQA`).
- `0B0Y`: a mutação, convertida para `X.0Ccr`. A sessão é campo do processador (`A00`), não parâmetro.
- `0Ccr.A00` é `X.0AG9 extends X.0A8H`: `A04` = id da conversa, `A02` = id do item, `A03` = client_context.
  Só ids. O modelo da mensagem (`01hK`/`02jG`) não entra no processador.

Chave de fila (`X.0BPc.BMl`): `"secondary-" + thread_id`, a mesma de `send_thread_seen_marker`.
A fila é gravada no `direct.db` (`X.04JB.A01` → `DirectSQLiteDiskIO`).

### 4.2 Quem enfileira e se acontece com `view_mode=permanent`

`DirectVisualMessageViewerController.A0C` (classes19), ao exibir o item no visualizador:

```java
if (06wD.areEqual(userSession.userId, c0s2r.A0L) || (r2 = ...CpC(threadKey, itemId)) == null) return;  // não envia do próprio
if (!c0s2r.A0S || r2.A28(...)) {
    hashSet.add(itemId);                         // uma vez por abertura do visualizador
    r14.A00++; r11.A11 = true;                   // contagem e "visto" locais, gravados no direct.db
    02ur.A0E(((0DKm) r11).A0V == 01iJ.A0o);      // 01iJ.A0o = EXPIRING_MEDIA ("raven_media")
    ...
    0AG9 m = new 0AG9(threadKey.A00, r2.A0o(), r2.A0n(), 0S8Z.A00());
    r5 = new 0Ccr(...); r5.A00 = m;
    04yx.A0T.A01(userSession).A0E(r5);          // MutationManager.dispatch
}
```

Não há teste de `view_mode` nesse caminho; o mesmo controlador trata `"permanent"` (ramo do player em
`A0F`) e `once`/`replayable` (`A0Z`). O `GhostPermanentViewHook` reescreve só `view_mode`; o tipo continua
`raven_media`. Conclusão: com Visualização única ilimitada, a mutação **continua sendo enfileirada** ao abrir.
Em modo replay (`A1F`) a mutação é `05vv` (`send_visual_item_replayed_marker`, `.../item_replayed/`).
Confirmação em aparelho ainda recomendada (log no hook de `05hc.H1k`).

### 4.3 Corpo e outras rotas

`05hc.H1k`: `POST direct_v2/visual_threads/{thread_id}/item_seen/` com `item_ids="[item_id]"`,
`original_message_client_context=client_context` (opcional) e `target_item_type=raven_media`.

Outras rotas de "visto"/consumo:

| Mutação | Rota | Observação |
|---|---|---|
| `send_permanent_media_item_seen_marker` (`05hk`, `09SI`) | `visual_threads/{t}/visual_items/{i}/seen/` com `thread_id`, `item_id`, `mutation_token`, `client_context` | Nenhum construtor de `09SI` fora do desserializador nos dex lidos (1, 2, 4, 5, 9, 12, 19) |
| `send_visual_item_replayed_marker` (`05vx`) | `visual_threads/{t}/item_replayed/` | Repetição |
| `mark_ephemeral_item_ranges_viewed` (`05yr`) | GraphQL `xig_direct_mark_ephemeral_item_ranges_viewed` | **Não passa por `/mark_ephemeral_item_ranges_viewed`**: o filtro de URL do `IGNetworkInterceptor` não pega; quem bloqueia é o hook de `GhostEphemeralKeepHook` |
| `send_thread_seen_marker` (`05gq`) | GraphQL `xig_direct_item_seen` | Visto normal; fora do escopo |

### 4.4 Depois do "visto"

No cliente, o estado local muda **na abertura**, antes e independentemente do envio: `02jG.A00++`,
`01hK.A11 = true`, gravação no `direct.db`. O que o servidor devolve na sincronização seguinte não está no
cliente; precisa de teste com conta própria.

Efeito colateral do bloqueio atual: `GhostViewOnceHook` faz `setResult(null)` em `H1k` sem chamar o callback
`0ZbD`. A mutação fica em "executing" na fila `secondary-{thread}` e continua gravada no `direct.db`, então é
redespachada a cada início do processo. Duas consequências a confirmar em aparelho: (a) desligar a opção
envia de uma vez todos os "vistos" acumulados; (b) mutações posteriores da mesma fila (visto normal da
conversa) podem esperar atrás da que nunca termina.

Consequência para o desenho: o envio depois de guardar pode **deixar passar a mutação que o próprio
Instagram já enfileirou** para aquele item (liberação pontual em `H1k` + `ViewOnceReadPolicy`), em vez de
construir `0Ccr` à mão. Os argumentos certos já estão na fila.

### 4.5 Histórico: tipos e cobertura de páginas

- `X.01iJ` tem 128 tipos em 454 (`text`, `link`, `media`, `raven_media`, `visual_media`, `voice_media`,
  `reaction`, `action_log`, `reel_share`, `xma_*`, `clip`, `story_share`, `encrypted`, `opaque_message`, ...).
  O espelho deve guardar o nome bruto do tipo e o JSON, não um enum próprio.
- `X.01Fo` é criado em `X.01CY.A02` (`DirectMessageRowDataGenerator.toMessageRowData`), chamado por
  `X.01CN.A02` (`DirectThreadDataViewModel.snapshotMessagesAndConvertToMessageRows`) para **toda a lista
  da conversa em memória** (`0Ezo.A04`), não só para as linhas visíveis. Páginas antigas, do servidor ou do
  cache, passam por `01Fo` quando entram no snapshot da conversa aberta.
- Páginas do servidor também passam por `X.0AYL.A0x` (REST, 20 itens, cursores), já observado por
  `installNativePageCapture`. Mensagens que chegam com a conversa fechada só passam por `01Fo` ao abrir.
- Tipos `encrypted`/`opaque_message` indicam conversas com criptografia de ponta a ponta, cujo conteúdo
  pode não vir em `01hK`. Não investigado.
