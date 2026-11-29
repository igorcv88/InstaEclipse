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
