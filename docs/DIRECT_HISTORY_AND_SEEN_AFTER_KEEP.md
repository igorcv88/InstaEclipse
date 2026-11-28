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
