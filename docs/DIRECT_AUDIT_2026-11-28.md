# Direct, rodada 2026-11-28: triagem, causas e estado

Base: PR #11 (head anterior 6ed3cf34), Instagram 454.0.0.0.55, corpus local `C:\Users\igorv\ig454`
(JADX 1.5.3), log físico de 21:06:30–21:08:30 (S25 Ultra, Android 17, LSPosed).

Cada item separa: **implementado** (código no PR), **compilado**, **teste unitário** (JVM, Robolectric
onde há SQLite), **integração** (IPC real entre processos) e **validação física**. Nesta rodada nada
passou de "teste unitário": integração e validação física dependem do aparelho.

## 1. Notificações duplicadas / conversa volta a "não lida" (problema 7)

### Cadeia causal (demonstrada estaticamente no bytecode do 454, falta o aparelho)

1. Os "vistos" do Direct são mutações persistentes do MutationManager `X.04yx`. O registro `X.04zk`
   põe `send_thread_seen_marker` (processador `05gq`), `send_visual_item_seen_marker` (`05hc`) e
   `send_reaction` (`05fm`) na **mesma fila**: a chave é `0BPc` = `"secondary-" + thread_id`.
2. O agendador `C04yx.A00` só considera, por fila, a **primeira** mutação em `queued` (com o backoff
   vencido) ou `executing`; se ela estiver `executing`, a fila inteira não anda. É FIFO estrita.
3. O despachante `X.0955.handleMessage` marca a mutação `executing` (persistido em direct.db) e chama
   `0ZAc.H1k(telemetria, callback 0ZbD, mutação)`. Só o callback (`0BQB.Fso(erro, String)`) a tira de
   `executing`. O watchdog de tempo (msg 3 → `A08`) só existe se a flag remota `36327950081939429L`
   estiver ligada.
4. O `GhostViewOnceHook` antigo fazia `setResult(null)` em `05hc.H1k` **sem chamar o callback**. A
   mutação de visto de visualização única ficava `executing` para sempre na cabeça de
   `secondary-<thread>`.
5. Daí em diante nenhum visto normal (nem reação) daquela conversa sai do aparelho. O servidor continua
   com a conversa não lida; após refresh ou reinício o Instagram reconcilia com o servidor, a conversa
   volta em negrito e a notificação reaparece. **Independe de "Ocultar visto do DM"**, porque a fila é
   bloqueada pelo hook de visualização única, não pelo de visto normal.

O `GhostDMSeenHook` já fazia certo no visto normal (`05gq.H1k`): chama `done.invoke(callback, null, null)`.

### Correção

- `MutationCallbacks.acknowledge` encontra o único método `void (Object, String)` da interface do
  callback e chama `Fso(null, null)`: a mutação sai como "uploaded" e a fila anda. Interface ambígua →
  não reconhece (e não bloqueia: deixa o Instagram executar).
- `GhostViewOnceHook` passa a delegar a `ViewOnceSeenAfterKeep.onReporter`, que sempre confirma o
  callback quando segura a chamada.

### Como confirmar no aparelho

Script `scripts/adb_direct_validation.sh`, passo 5: conta B manda texto; abrir uma vez; puxar o inbox.
Antes da correção, uma visualização única aberta na mesma conversa reproduz a volta a "não lida".
Depois dela não deve reproduzir. Em `adb shell` com root, contar em direct.db (só leitura) as mutações
`executing` antigas da fila `secondary-*` também confirma.

## 2. "Enviar visto após guardar na biblioteca"

- **Padrão agora desligado** (`FeatureFlags`, `SettingsManager`, `FeaturesFragment`). O padrão final
  só muda depois da validação física.
- Estados por mídia: `released` (copiado e mostrado; pode sair) e `confirmed` (o servidor respondeu
  2xx). Só esses dois são persistidos. "Em voo" e tentativas ficam em memória e expiram (120 s; 5
  tentativas). A entrada legada `sent` migra para `released`, não para `confirmed`.
- **Prova de entrega**: quando a chamada do Instagram sai, o callback dela é embrulhado num `Proxy`
  que repassa tudo ao original e registra o resultado real (`Fso(null)` = ok, erro = falha). Enfileirar
  ou executar não conta como entrega (comentário P2 do Codex nº 1).
- O gatilho "cópia mostrada" agora exige: o módulo confirmou a cópia **nesta abertura da conversa**
  (consulta nova, ou cache com `confirmed == generation`) **e** o frame foi comprometido
  (`registerFrameCommitCallback` no API ≥ 29, `postOnAnimation` no 28) com a linha ainda mostrando a
  cópia. Bitmap vindo só da memória não dispara mais.
- Conversa na lista de permissões de visto: `PASS_THROUGH`, o Instagram manda como sempre.
- O interceptor de rede só deixa passar `visual_threads/.../item_seen/` de conversa liberada e fora da
  lista de permissões; a consulta não consome a liberação (evita a dupla interceptação).

### Lacuna conhecida (não resolvida)

Abrir a cópia pelo visualizador da biblioteca não gera mutação no Instagram, então nada é segurado e
nada sai. Para mandar o visto nesse caminho seria preciso montar a mutação (`0Ccr`/`0AG9`) e
despachar por `MutationManager.A0E`, o que exige estudar o construtor de
`DirectVisualMessageViewerController.A0C` (classes19). Não foi feito: é ação no servidor e não pode
ser especulativa.

## 3. Bolha instantânea

| Item | Estado |
| --- | --- |
| `onCopyShown` disparado por bitmap antigo de cache | **Corrigido** (ver §2) |
| Espera bloqueante de 60 ms na thread principal | Mantida, agora **medida** (`inline_index result=awaited/late main_thread_ms=`). Ela só acontece na primeira abertura da conversa no processo |
| Ida e volta por linha na primeira abertura | **Reduzida**: o `inline_index` traz junto as miniaturas já codificadas (até 24, até 480 KB); as demais são codificadas em segundo plano para que a consulta da linha acerte |
| Mapa de índices sem limite | **Limitado** a 16 conversas (LRU) |
| Placeholder quadrado → salto de altura | **Pendente**: `LibraryItem` não guarda dimensões; precisa de coluna nova e migração |
| Reaplicação a cada rebind | **Pendente**: medir com o traço `inline_presented` antes de mexer |
| Codex PR #10: elegibilidade da miniatura antes de reusar o cache; restaurar conteúdo nativo quando o placeholder falha | Não reauditados linha a linha nesta rodada. O caminho novo (miniaturas no índice) só preenche o cache com respostas do módulo desta abertura, sem atalho para a confirmação |

## 4. Histórico offline

| Item | Estado |
| --- | --- |
| Colisão de hash (Aa/BB), A→B→A, descarte silencioso, ack parcial lido como total | Corrigido, testado (`MirrorQueueIntegrityTest`, RED 4/4 no código antigo) |
| Fila perdida ao matar o processo | Diário com CRC em `noBackupFilesDir` do Instagram; tolera cauda rasgada (`MirrorJournalTest`) |
| Cópia incompleta sobrescrevendo completa; revisões; desfeitas; apagar; paginação | Corrigido, testado (`MessageMirrorIntegrityTest`, 2500 linhas por índice) |
| Banco do espelho em backup | Excluído (`BackupRulesTest`, RED 2/2 antes) |
| `native_page` com 0 eventos no aparelho | O hook em `0AYL.A0x` está instalado mas não é o caminho de paginação real do 454. Agora cada saída é rastreada (`page_hook stage=reached`, `result=api_error/unscoped/no_items`). **Falta achar o caminho real** |
| `native_row_batch` acima de 512 linhas descartado | Limite subiu para 20 000 (só referências são copiadas); descartes viram `page_summary result=dropped_*` |
| "Salvar a conversa inteira" dizia "carregada" por qualquer motivo | Agora distingue `TOP_REACHED` / `STALLED` / `TIMEOUT` / `DETACHED` / `NO_LIST` / `STOPPED_BY_USER` e espera (até 30 s) a fila responder: `SAVED` / `SAVED_WITH_GAPS` / `PENDING` / `INTERRUPTED` (`SaveConversationOutcomeTest`) |
| Mensagem desfeita pelo outro lado | Marca `unsent_at` no espelho (IPC `mirror_unsent`); nunca apaga |
| Visualizador em WebView, com requisições de CDN passando | **Substituído** por RecyclerView com paginação por chave (`olderPage`, 200 por vez), mídia só do arquivo local (Glide), "Não guardado neste aparelho" quando falta, apagar conversa pelo menu |
| Integração na UI nativa do Direct | **Não feita.** Caminho investigado: responder à busca de página antiga com o desserializador do próprio Instagram a partir do espelho, ou injetar modelos no store da conversa. Sem o ponto real de paginação (linha acima) não há onde ligar. A tela própria fica como fallback |

## 5. Triagem do laudo

| Achado | Classificação |
| --- | --- |
| Visto de visualização única travando a fila `secondary-` | Defeito comprovado (estático), corrigido |
| `sent` gravado antes da entrega | Defeito comprovado, corrigido |
| Igualdade por `hashCode` na fila | Defeito comprovado, corrigido |
| Descartes silenciosos na fila e nas páginas | Defeito comprovado, corrigido / rastreado |
| Cópia antiga contando como "mostrada" | Defeito comprovado, corrigido |
| `native_page` nunca dispara | Divergência de requisito: hook no lugar errado; pendente |
| `GhostEphemeralKeepHook.hookServerPing` | Inerte no 454 (a string só aparece em métodos não-void); sem efeito, sem risco |
| Espera de 60 ms na thread principal | Risco de execução, agora medido |
| Salto de altura do placeholder | Limitação de arquitetura (sem dimensões), pendente |
| Visualizador WebView | Divergência de requisito (rede), corrigido |
| Integração nativa | Limitação de arquitetura, pendente com evidência |
| Ação de visto no visualizador da biblioteca | Limitação de arquitetura, pendente |

## 6. Contratos a confirmar no aparelho

1. `Fso(null, null)` em `0BQB` move a mutação para "uploaded" sem efeito colateral visível.
2. O resultado real de `05hc.H1k` chega pelo callback (o HTTP callback recebe o mesmo `0ZbD` via
   `0CM6.A01`).
3. O caminho de paginação de mensagens antigas no 454 (qual classe recebe a página).
4. `registerFrameCommitCallback` dispara para linhas Compose do Direct (a linha é uma `View` hospedeira).
5. `selected.identity()` do `KeepUnsentMessagesHook` é o `item_id` do servidor (quando é o
   `client_context`, o `markUnsent` não marca nada e o traço diz `marked=false`).

## 7. Testes

553 testes, 0 falhas, 2 ignorados (`:app:testDebugUnitTest`). `lintDebug`: 0 erros. `assembleDebug` ok.
Novos desta rodada: `SeenAfterKeepPolicyTest` (reescrito), `MutationCallbacksTest`,
`SaveConversationOutcomeTest`. Para a política de visto e para o resultado do "salvar tudo" não há RED
contra o código antigo, porque a API mudou e o teste não compila contra ela; o defeito antigo está
descrito acima com a linha de código responsável.

---

# Terceira validação física (log `instaeclipse_validation_v2.log`, APK de `6e91331d`)

## Matriz de regressão (cinco testes do aparelho)

| Teste | O que o usuário viu | Causa encontrada | Estado nesta rodada |
| --- | --- | --- | --- |
| T01 abrir cópia (View, `inline_tile`) | Funcionou | n/a | Preservado: mesmo caminho, agora com `inline_tap path=view` e `gallery_open stage=...` |
| T02 rolar uma conversa nova | Substituição ok | n/a | Sem mudança |
| T03 rolar e voltar até uma cópia | Atraso perceptível às vezes | Hipótese: índice e cache presos ao token estrito, refeitos depois de cada invalidação (ver T04) | Índice e cache agora presos à *abertura* da conversa; medir de novo |
| T04 abrir cópia (Compose, `EXPIRING_MEDIA`) | Não abriu até sair e voltar | Ver abaixo (causa demonstrada no código, falta confirmar no aparelho) | Corrigido, com instrumentação de toque e launcher |
| T05 reabrir conversa salva | Teve de carregar tudo de novo | O Instagram não lia nada do espelho; o observador de páginas estava no caminho REST, que o aparelho não usa | Observador movido para o ponto comum; página antiga respondida localmente quando o Instagram falha (experimental) |

## T04: por que o toque no Compose morria em silêncio

1. O toque (View e Compose) passava por `CurrentConversation.revalidate(activity, foreground)`, que
   exige o **mesmo token estrito** capturado no bind.
2. Esse token é invalidado por qualquer `Fragment.performResume/performPause`, por qualquer
   `onActivityPaused/Resumed` e por qualquer resolução que falhe (`unresolved()` chama
   `state.invalidate()`). Um modal, uma folha inferior ou o visualizador aberto sobre a conversa
   bastam. O log mostra uma `TransparentModalActivity` nativa às 21:53:43, antes do T04.
3. Uma linha que não foi religada depois disso guardava o token morto. Todo toque voltava no
   primeiro `if` de `DirectGalleryLauncher.open` **sem log nenhum**. Sair e voltar religa as linhas,
   o que explica a recuperação relatada. Linhas View são religadas com mais frequência, o que
   explica o T01 funcionar.
4. O mesmo token também era a chave do índice e do cache "confirmado nesta abertura". Cada
   invalidação refazia o índice (no log, dois `inline_index result=ok` para a mesma conversa em
   0,5 s, 21:54:13.978 e 21:54:14.474) e invalidava a confirmação das miniaturas.

**Correção sem enfraquecer a identidade:** `ConversationState.Token.openId`. Ele só muda quando muda o
dono (fragment), o cabeçalho, a conta ou a conversa, incluindo A → B → A. Ele sobrevive às
invalidações de ciclo de vida. O toque agora exige: a linha ainda mostra a cópia desta mensagem, o
recurso está ligado e `CurrentConversation.whyNotStillOpen` não dá motivo (resolve agora a mesma
abertura). O token estrito continua valendo para tudo que já o usava. Testes: `ConversationOpenTest`
(RED: não compila sem `openId`), `BubbleTapTest` (gesto: dentro/fora, cancelamento pela lista,
rolagem que volta, ponteiro extra).

**Instrumentação nova:** `inline_tap path=compose action=down|up|cancel`,
`inline_tap result=refused reason=row_rebound|feature_off|unresolved|new_open|other_activity`,
`gallery_open stage=refused_before_request|request|request_failed|token|busy|activity_gone|refused_before_launch|launched|launch_failed`,
e `inline_compose result=stale_result reason=...`, que agora também tira o placeholder em vez de deixá-lo.

## T05 / paginação nativa: o caminho real do 454

Bytecode (dexdump) e JADX de classes3/4/5/7/18:

- `DirectRepositoryImpl.A04` e `X.0kzZ.A00` escolhem por `C0008010u.A0B`: `"graphql"` →
  `DirectThreadApi.A01` (query `IGDirectGetThreadAndPaginatedMessageListQuery`), `"rest"` →
  `DirectThreadApi.A0D` (`direct_v2/threads/%s/`, `cursor` + `direction`).
- Páginas antigas: `X.08IJ.BM1` (GraphQL, `prev_cursor_item_id`, `A0G` = paginação) e `X.0AYL.A0q`
  (REST).
- Os dois entregam a resposta em **`X.04rC.A06(07iS, 02Qh, 04rC, 02Qx op, 0Ir8 resposta, …)`**. O
  antigo observador ficava em `X.0AYL.A0x`, só REST. O aparelho usa GraphQL, daí 0 eventos `native_page`.
- `X.0R7T` = página: `(01hK, 0ah9, 0ISr, start_cursor, end_cursor, prev_cursor, List mensagens,
  has_previous_page, has_next_page)`. Os nomes foram confirmados pelo `hashCode` dos campos GraphQL
  lidos em `08IJ.A01` (`has_previous_page` = 1547858418, `paginated_message_list` = 1321353736, …).

**Feito:** o observador agora fica em `04rC.A06`. Ele rastreia `op=` (classe da operação) e `reason=`
(motivo da busca). Uma página nativa nunca é descartada por fila cheia (limite 64; o lote de linhas
continua em 8). `NativePages` registra páginas, mensagens e `has_previous_page=false` (início dito
pelo servidor). O "salvar tudo" aceita esse sinal como início alcançado.

## Histórico local dentro da conversa nativa (experimental, desligado por padrão)

Opção "Experimental: mostrar mensagens antigas salvas na conversa quando o Instagram não consegue
carregá-las (offline)".

- `X.01hN` é o JsonHelper simétrico de `X.01hK`: `A00(gerador, msg)` é exatamente o serializador
  cujo JSON o espelho guarda, e `parseFromJsonParser` o lê de volta (`X.02dt.A00(String)` cria o parser).
- `X.08IJ.A04(Throwable)` é a falha da página. Sem rede termina em "GQL Temporary failure, will not
  retry". `X.08IJ.A03(0Ir8)` aceita uma resposta pronta e segue o mesmo caminho do sucesso.
- `DirectNativeHistory` só age na falha de uma busca de página **antiga**. Ela consulta o módulo
  (`mirror_page`) pelas mensagens guardadas estritamente antes da mensagem-fronteira que o Instagram
  tem, na mesma conta e conversa. Ela as reconstrói com o leitor do próprio Instagram e entrega
  `0Ir8(0R7T(…))` a `A03`.
- Sem nada guardado, ou se a fronteira não estiver no espelho, roda a falha original do Instagram.
- Nada é escrito no banco do Instagram por este código e nenhuma requisição é enviada.
- Mensagens desfeitas pelo outro lado não são devolvidas como vivas.
- `MirrorLocalPageTest` cobre:
  - páginas estritamente mais antigas;
  - caminhada até o início sem lacuna nem duplicata (437 mensagens);
  - fronteira desconhecida;
  - isolamento de conta e conversa;
  - mensagens desfeitas.
  O teste pegou um defeito real no `more` durante o desenvolvimento.

**Contratos a confirmar no aparelho:**

1. A lista de `0R7T` aceita os `01hK` vindos de `01hN` sem `thread_key` preenchida (o parser REST
   `C0CHD` faz o mesmo).
2. O Instagram deduplica por `item_id` quando, já com rede, a página do servidor traz as mesmas
   mensagens.
3. O formato do `prev_cursor_item_id` aceito pelo servidor é o `item_id`. Se não for, a próxima página
   com rede falha e volta a ser respondida localmente (sem dano). Reabrir a conversa reinicia.
4. As mensagens injetadas são gravadas pelo próprio Instagram no `direct.db`? Se forem, ficam como
   cache dele, o que é o comportamento esperado de "local-first". Mesmo assim isso precisa ser
   observado antes de ligar por padrão.

**Ainda não feito:** responder do espelho *com* rede (local-first de verdade, sem esperar a falha). Isso
exige provar que a faixa guardada é contígua até a fronteira (cobertura por faixas). Também falta
tratar a falha REST (`0AYL`), que o aparelho não usa hoje.

## Estado de visualização

Um único `held … queue_acknowledged=true` (21:53:43.579), sem `delivery result=confirmed`. Isso prova
só o estado local: a fila foi liberada. Não prova envio, abertura nem leitura no remetente. O envio
remoto de visto **não** está validado.

## Testes desta rodada

571 testes, 0 falhas, 2 ignorados. `lintDebug` com 0 erros. `assembleDebug` ok.
Novos: `ConversationOpenTest`, `BubbleTapTest`, `NativePagesTest`, `MirrorLocalPageTest`, e mais um
caso em `SaveConversationOutcomeTest`.
