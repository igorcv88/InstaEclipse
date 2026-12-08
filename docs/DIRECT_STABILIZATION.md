# Estabilização do Direct

Base `7e3f8525e845ac1ddc914410a68fd74834a668ae`, merge do PR #11, com CI anterior aprovado no run 46491117875. O PR #12 continua independente na branch de espectadores. A versão mais recente do fork publicada antes desta rodada era v0.8.7. A API voltou a responder 404 para `ReSo7200/InstaEclipse`. A última integração identificada é a v0.8.3 no PR #4. Nenhum patch de outro fork entrou.

A biblioteca e os hooks com assinaturas fixas do Direct são habilitados para Instagram 454.0.0.0.55, versionCode 386005100. O 455.0.0.8.72 aparece como versão de referência dos hooks gerais vindos do upstream. O requisito de versão da biblioteca continua em vigor. Keep Unsent usa descoberta dinâmica e depende do reconhecimento independente do store, dos modelos e do reconciliador.

## Correções

- View e Compose tratavam qualquer bitmap já aplicado como confirmação de uma resposta positiva. Ambos comparam agora pacote, conta, thread, parte e direção, SHA-256 da cópia e hash dos bytes da miniatura. Um resultado diferente troca a imagem. Resposta nula, erro ou fila cheia restauram o conteúdo nativo no binding correspondente.
- A chave do bundle de prefetch usava apenas a mensagem. Um índice com o mesmo ID em duas direções podia sobrescrever a entrada de uma direção com os bytes da outra. O bundle e o cache decodificado usam a direção junto ao ID. A abertura da conversa e o número da consulta controlam a aplicação de resultados positivos e negativos. O prefetch aquece cópias no mesmo open quando ainda não há uma consulta direta para a chave.
- O Compose determina a direção pelo campo do remetente do modelo nativo, o mesmo campo usado na ação de mídia do 454. Exige concordância entre o thread do modelo, as props da conversa quando disponíveis e o thread em tela. Nenhum lookup tenta a direção oposta.
- O renderer consome IDs definitivos. A captura e a serialização do espelho rejeitam o ID se for igual a `client_context`. O servidor ainda é a fonte de confirmação do novo ID. A alteração não migra vínculos antigos criados por versões anteriores.
- O Unsent limita a revogação ambígua a IDs presentes na remoção e ao store/thread correspondente. A recriação observada do thread entry pode transferir os modelos transitórios do mesmo store e conta. O reconciliador existente revalida sender, ID, sessão, lista e ordem antes de reinserir.
- O espelho recebe `messageId` definitivo, com o remetente verificado, pelo IPC de Unsent. A migração v3 grava o evento antes ou depois da chegada da página e conserva `unsent_at` em observações tardias. A exclusão da conversa espelhada remove seus eventos.
- Novas entradas verificadas de `UnsentLog` guardam conta e remetente. A marca durável exige conta, conversa, ID e remetente. Entradas antigas sem conta continuam no histórico, mas não geram marca por ID global. A exclusão do histórico revoga a retenção correspondente.

## Interações revisadas

| Fluxo | Contrato entre componentes | Validação pendente no host |
| --- | --- | --- |
| Biblioteca, consolidação, salvar conversa e downloads (#7, #8, #9) | O scanner e os observadores serializam a mensagem original com `X.01hN`. `DirectStoreRow` usa o payload principal e preserva chaves individuais de carrossel. A captura pode usar o envelope do lote para identificar o thread. | Foto após resposta a story e modelos sem thread em snapshots e páginas. |
| Ghost Ephemeral Keep e captura (#8) | A reescrita de `view_mode` registra o modo original por modelo/mídia. A captura consulta esse registro ao classificar. | Ordem real dos callbacks se o host produzir clones ou substituir o modelo visual. |
| Biblioteca, cache e launcher (#10, #11) | O índice aquece. O provider confirma a cópia exata. Os guards do launcher verificam a seleção antes do IPC e do launch. | Rebind, retorno de modais e gestos em Compose. O listener nativo fica instalado. O interceptador de toque assume somente gestos iniciados dentro da cópia exibida. |
| Keep Unsent, marker, contexto e Bulk Unsend | O lookup nativo valida conta e remetente. Bulk Unsend e delete local deixam a remoção seguir. O marcador usa escopo vinculado à linha. | Classificação nativa da expiração, atributo do delete local e sequência de callbacks em lote. |
| Hide DM Seen, Hide View Once e After Keep (#4, #5, #11) | O isolamento visual-only continua. After Keep só recebe apresentação de um frame com a cópia confirmada. A entrega continua dependente do callback da mutação. | Leitura comum após reinício, recibo visual, retorno de modal e duplicação. |
| Histórico offline e paginação (#11) | O visualizador independente continua. O fallback nativo opt-in usa o limite `X.08IJ` e o destino `X.04rC.A06` documentados para 454. A página nativa local exclui mensagens com marca durável. | Cursor real, reconexão, destino das páginas locais reconstruídas e persistência nativa. |

## Limites e validação

A fixture com mídia de resposta a story confirma a seleção do payload principal na forma sintética testada. O relato físico do thumbnail incorreto ainda não foi reproduzido. O catálogo não foi alterado para reatribuir vínculos antigos. Para distinguir captura errada de seleção ou overlay, compare o alias da parte entre `host_queue`, `inline_lookup`, `inline_result` e `inline_presented` durante a reprodução. O trace fornece o alias da cópia e as gerações do open, consulta e binding. A alteração de catálogo é revalidada na próxima consulta do binding. Uma linha continuamente visível não recebe notificação imediata de alteração do catálogo.

O espelho mantém o estado da mensagem após desligar o processo. A bolha nativa depende do modelo que o Instagram conserva ou de modelo transitório dentro do mesmo processo. Ainda falta confirmar um caminho seguro para reconstruir a bolha após reinício, inclusive os contratos de ordem, lista e persistência. Compare `unsent_remove`, `unsent_entry`, `unsent_reconcile` e `mirror_unsent` quando a bolha desaparecer. Histórico offline e retenção nativa podem divergir. O caminho experimental de paginação continua opt-in.

Os novos testes cobrem ordem de consultas, A → B → A, evicção, revisão e escopo, seleção em JSON e alias temporário, remoção ambígua, recriação da entrada, remoção do histórico e Unsent antes do primeiro upsert. Os binds nativos e Compose e o fluxo inteiro IPC/Android ainda precisam de aparelho. A execução local de `./gradlew testDebugUnitTest lintDebug assembleDebug` foi bloqueada no download do wrapper. Os workflows do repositório seguem sendo a fonte de CI e assinatura.

Use [termux_direct_stabilization.sh](../scripts/termux_direct_stabilization.sh) para a rodada manual. O script grava apenas a tag de diagnóstico, desativada por padrão, e encerra cada trecho com Enter. Ele preserva o logcat e os dados do app.
