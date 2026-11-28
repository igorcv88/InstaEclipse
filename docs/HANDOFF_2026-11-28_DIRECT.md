# Handoff 2026-11-28: Direct (bolha instantânea, visto após guardar, histórico offline)

Branch `ccr-68fe0819-e1znpe`, PR #10. Análise técnica completa em
[DIRECT_HISTORY_AND_SEEN_AFTER_KEEP.md](DIRECT_HISTORY_AND_SEEN_AFTER_KEEP.md). Este arquivo é o roteiro
para continuar no terminal local.

## Estado

| Frente | Estado |
|---|---|
| 1. Bolha substituída sem atraso | Implementado e compilado contra API 34; 97 testes JVM passam. **Falta validar em aparelho** |
| 2. "Visto" após guardar | Só desenho. Bloqueado por descompilar o reporter em 454 |
| 3. Histórico offline | Viabilidade feita. Recomendação: espelho próprio + tela própria (opção A). Nada implementado |

## Preparação local

```sh
git fetch origin ccr-68fe0819-e1znpe && git checkout ccr-68fe0819-e1znpe
./gradlew :app:testDebugUnitTest --tests 'ps.reso.instaeclipse.library.core.*'
./gradlew :app:assembleDebug
adb shell setprop log.tag.IEDirectTrace DEBUG
```

Corpus 454: release rascunho `apk-454-corpus`, asset `Instagram_454.0.0.0.55.tar.gz` (base.apk + splits).

## Frente 1: validar no aparelho

Abrir uma conversa com visualização única já guardada, fechar o Instagram (matar o processo) e reabrir a conversa.

Esperado no logcat (`adb logcat -s IEDirectTrace`):

- `inline_index result=loaded count=N` uma vez por abertura; `result=late` indica que o módulo estava frio (passou dos 60 ms).
- Primeira abertura: `inline_visual`/`inline_compose result=placeholder` seguido de `result=applied`.
- Reabrir ou rolar: `result=applied` direto, sem `placeholder` (cache acertou).
- Nenhuma bolha nativa visível antes da foto. Gravar a tela a 60 fps para confirmar frame a frame.

Se algo falhar: `InlineCopyCache.FIRST_INDEX_WAIT_MS` (60) e `PREFETCH` (24) são os ajustes. O espaço neutro é a constante `PLACEHOLDER` em `DirectInlinePreview`.

## Frente 2: visto após guardar

### Passo 1: investigação (necessária antes de qualquer código)

```sh
mkdir -p ig454 && tar xzf Instagram_454.0.0.0.55.tar.gz -C ig454 ./base.apk
cd ig454 && unzip -o base.apk 'classes*.dex' -d dex
grep -lac 'visual_threads/%s/item_seen/' dex/*.dex      # classes12.dex
jadx --no-res -d out12 dex/classes12.dex
grep -rl 'visual_threads/%s/item_seen/' out12
```

Responder, com trecho de código:

1. Os 3 parâmetros do reporter (`void`, usa `direct_v2/visual_threads/%s/item_seen/` e `raven_media`). Qual é a sessão, qual é a conversa, qual é o item? Ele aceita só ids ou exige o modelo da mensagem (`X.01hK`/`X.02jG`)?
2. Quem chama o reporter ao abrir uma visualização única. Com `view_mode` reescrito para `permanent` (Visualização única ilimitada), essa chamada ainda acontece?
3. Qual é o corpo da requisição (`item_ids`, `client_context`, outros campos) e se há outra rota de "visto" para efêmeras: `IGNetworkInterceptor` já descarta `/mark_ephemeral_item_ranges_viewed` quando `keepEphemeralMessages` está ligado.
4. O que o servidor e o cliente fazem depois do "visto": o Instagram troca a bolha por "expirada" na próxima sincronização? A linha `X.0ThE` (tile expirado) já é coberta por `DirectInlinePreview`, então a cópia continuaria visível, mas isso precisa ser confirmado.

### Passo 2: implementação (depois das respostas)

- Flag `viewOnceSeenAfterKeep`, **ligada por padrão** (opt-out), em `FeatureFlags`, com leitura e gravação em `SettingsManager` (mesmo padrão de `directMediaConsolidation`, linhas ~145 e ~421). O switch vai em `FeaturesFragment.buildDownloaderDefs` e em `DialogUtils` (bloco da biblioteca), com strings em `values/` e `values-pt/media_library.xml`.
- Gatilho: em `DirectInlinePreview.apply`/`applyCompose`, com miniatura real (nunca o espaço neutro), linha efêmera e `selection.fromMe == false`. O modo original vem de `GhostPermanentViewHook.originalMode` e precisa ser `once` ou `replayable`. Repassar o modo até a linha, porque hoje ele não chega lá.
- Novo `ViewOnceSeenAfterKeep` (em `mods/ghost`): fila no processo do Instagram, uma vez por (conta, conversa, item), com registro persistente (SharedPreferences do processo ou meta da biblioteca) para não reenviar ao reabrir.
- Envio pela chamada do reporter com os argumentos certos, usando um `ThreadLocal` de liberação (padrão `GhostDMSeenHook.FORCE_SEND`). Liberar o próprio hook de `GhostViewOnceHook` **e** `ViewOnceReadPolicy.blocksPath` em `IGNetworkInterceptor`, só para aquele item. Nunca desligar o bloqueio geral.
- `ReadReceiptWhitelist` continua valendo. A opção não envia "visto" de mensagem normal.
- Teste JVM da política (quando envia e quando não envia), no estilo `ViewOnceReadPolicyTest`.

### Passo 3: validação

Com uma conta de teste própria como remetente: confirmar que "aberto" aparece só depois de a cópia ser exibida, uma vez só, e que as notificações repetidas param. Essa última é hipótese, não fato.

## Frente 3: histórico offline (opção A)

### Fase 1: espelho de mensagens

- Ponto de captura: o construtor de `X.01Fo` em `DirectLiveCapture`. Hoje ele serializa o modelo com `X.01hN` e descarta o que não é mídia (`DirectStoreRow.parse`). Criar um caminho paralelo para **todos** os tipos.
- Investigar no corpus: tipos de `X.01iJ` (texto, link, reel_share, voice_media, reações, `action_log`); onde chegam unsend e edição (`KeepUnsentMessagesHook`, `EditHistoryHook` já interceptam); se as páginas antigas passam todas por `X.01Fo` ou só as renderizadas (o handoff anterior marca "fluxo de páginas ao vivo" como não feito).
- Banco no processo do módulo (não no do Instagram). Esquema inicial:

```sql
CREATE TABLE messages(
  account_key TEXT NOT NULL, thread_key TEXT NOT NULL, item_id TEXT NOT NULL,
  client_context TEXT, sender_id TEXT, item_type TEXT NOT NULL,
  timestamp_us INTEGER NOT NULL, text TEXT, json BLOB NOT NULL,   -- JSON comprimido
  unsent_at INTEGER, edited_at INTEGER, updated_at INTEGER NOT NULL,
  PRIMARY KEY(account_key, thread_key, item_id));
CREATE INDEX messages_order ON messages(account_key, thread_key, timestamp_us);
CREATE TABLE threads(account_key TEXT, thread_key TEXT, title TEXT, participants_json TEXT,
  oldest_us INTEGER, newest_us INTEGER, PRIMARY KEY(account_key, thread_key));
```

- Oferta por IPC em lotes, com o mesmo contrato de `DirectOfferContract` e `DirectLiveOfferQueue` (limite por lote, retentativa, idempotência por `item_id`). Atualização de unsend e edição é upsert, nunca apagar.
- Flag própria, desligada por padrão até validar.

### Fase 2: tela própria

- Atividade no módulo que abre a conversa inteira do espelho de uma vez (lista paginada só localmente), com mídia por `MediaLibrary.lookup` por `item_id`.
- `ChatExportHook` já renderiza conversa em HTML e serve de referência de layout e tipos.
- Entrada por `ThreadHeaderMenu` (cabeçalho da conversa) e pela tela da biblioteca.

### Fase 3: passado

O espelho só conhece o que o aparelho recebeu. Histórico antigo: o usuário rola a conversa até o início uma vez. Busca automática de páginas fica fora (mesma categoria de ação em massa da decisão 1 do `MEDIA_LIBRARY_HANDOFF.md`).

### Fora de escopo

Injetar o espelho na tela do Instagram (opção B) e escrever no `direct.db` (opção C). Motivos em `DIRECT_HISTORY_AND_SEEN_AFTER_KEEP.md`, seção 3.
