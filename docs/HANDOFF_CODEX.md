# Handoff para o Codex: porting do InstaEclipse 1.0.0 e Instagram 460

Estado em 25/12/2026. Repositório `igorcv88/InstaEclipse`, branch `ccr-a7b4f789-7019n8`, PR #15 (aberto, sem merge).
Instagram alvo do usuário: **460.0.0.30.74**. A 454.0.0.0.55 também precisa continuar funcionando.

## 1. Regras de trabalho

- Responder em português, de forma direta e técnica, sem elogios.
- **Nada de adb.** Teste no aparelho é o usuário instalando o APK e, se preciso, um script no **Termux** (há root). Script só lê
  e imprime um resumo, sem mensagens, nomes, tokens ou IDs.
- Offline não prova aparência. Só diga "corrigido" do que o usuário confirmou no aparelho; o resto é "implementado, não verificado".
- Não mesclar o PR sem pedido. Não mexer nem publicar o rascunho de release `460` (guarda o APK do Instagram usado aqui).
- Nunca versionar APK, chave, captura de tela ou vídeo do usuário (aparecem terceiros). Nunca apagar dados do Instagram.
- Não enfraquecer nem pular teste para ficar verde.
- Decisões já tomadas: manter o núcleo de mensagens desfeitas do fork; não trazer o patcher sem root do upstream; atualização pelo
  GitHub Releases do fork; módulos OTA de código do upstream desligados.

## 2. Compilar e verificar

Java 21 (Gradle também), Android SDK 36, `ANDROID_HOME` definido.

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug --continue
python3 .github/scripts/check-dex-seed.py
python3 tools/menu/gen_menu_index.py --check      # sem --check regenera; nunca editar MenuSearchIndex.java à mão
HOOKVERIFY_XMX=6g tools/hook-verify/run.sh --skip-gradle --apk <base.apk do 454 ou 460>   # rodar nas duas versões
```

- 4 testes de `OtaTest` falham quando se roda como root (`fileChangedOnThePhoneIsNotUsed`, `meteredNetworkStillBringsTheStopList`,
  `stopWorksEvenWhenTheNextDownloadFails`, `signedUpdateIsFetchedAndLocked`). Passam no CI. Qualquer outra falha é real.
- hook-verify de referência: 454 `OK=124 PARTIAL=8 FAIL=7 NO-HOOK=17`; 460 `OK=128 PARTIAL=6 FAIL=4 NO-HOOK=18`. Ele prova que o
  hook acha o alvo, não que a tela fica certa. Relatório em `tools/hook-verify/build/report.md`.
- Push na branch roda o CI. Depois dele, o workflow "Build signed InstaEclipse APK" gera o APK assinado (artefato expira em 1 dia).
- Se um host for bloqueado no seu ambiente, use um espelho permitido do Maven por init script, sem versionar.

## 3. Mapa do código

Raiz `app/src/main/java/ps/reso/instaeclipse`.

| Área | Onde |
|---|---|
| Entrada, instalação dos hooks, relatório de saúde | `Xposed/Module.java` |
| Hooks por tela (a cada `onResume`) | `mods/ui/UIHookManager.java` |
| Opções novas (chave, seção, textos, status) | `utils/feature/CatalogEntries.java`, `FeatureCatalog.java` |
| Menu dentro do Instagram / app companheiro | `utils/dialog/DialogUtils.java` / `fragments/FeaturesFragment.java` |
| Busca DexKit com cache | `utils/core/DexKitQueryCache.java`, `DexKitCache` |
| Vidro: material, parâmetros, lente, atualização ao vivo | `mods/ui/GlassLook`, `GlassConfig`, `GlassLens`, `GlassLive` |
| Vidro por superfície | `GlassTopBarHook`, `GlassPinnedBar`, `GlassPageButtons` (perfil), `GlassChatHook`, `GlassBubbleHook`, `GlassStoryBarHook` |
| Download em posts e Reels / em stories | `mods/media/PostReelDownloadButtons` / `InlineDownloadButtons` |
| Story em tela cheia | `mods/media/FullScreenStoryHook` |

Convenções:

- A primeira linha de todo hook é `JitGuard.tick(param.method)`.
- `ModuleLog.line` não escreve em release; `ModuleLog.error` escreve sempre.
- Nunca fixar nome ofuscado (`X.03xE` muda a cada versão): achar por string, assinatura ou id de recurso.
- Texto novo precisa estar em **todos** os idiomas (`TranslationsCompleteTest`).
- Teste com Robolectric precisa de `@Config(sdk = 33, application = Application.class)`.
- Um `SurfaceView` (vídeo) nunca pode entrar num blur.
- `GlassPageButtons` põe vidro sozinho sobre qualquer `GradientDrawable` cinza, opaco e arredondado dentro do cabeçalho do perfil
  (mínimo 24dp). Fundo translúcido escapa dele e fica esbranquiçado.

## 4. O que foi feito nesta rodada (nada confirmado no aparelho)

| Pedido | Implementação | O que pode dar errado |
|---|---|---|
| Card "Follows you" abaixo da bio, com vidro | `FollowBadge` cinza opaco (o vidro vem do `GlassPageButtons`); `ProfileFollowsYouHook.pushBio` reserva espaço embaixo da bio | Bio sem view própria cai no texto junto ao nome |
| Botão de download nos posts | Hook no `bindView` dos dois binders do feed; cobre as três barras do 460 | Ver 5.1 |
| Reels sem vidro nos botões | `GlassReelsButtonsHook` e a opção removidos | |
| Download do Reels entre Salvar e o menu | `openGap`: coluna sobe um espaço, o menu e o que vem depois ficam | A coluna é Litho; se o menu não for filho direto, o botão volta para cima da coluna |
| Download do story no topo, à esquerda do menu | `InlineDownloadButtons.placeStoryButton`, sem vidro, também nos stories próprios | Cards de anúncio com o menu em `FrameLayout` ficam sem botão |
| Story em tela cheia | `FullScreenStoryHook`: escala mídia e figurinhas juntas; cabeçalho e barra ficam no lugar | Ver 5.2 |
| Margem lateral na barra do story | `GlassStoryBarHook.keepSide`, 16dp dos dois lados (exige o vidro da barra de story ligado) | |

Opções envolvidas: `download_button_posts`, `download_button_reels`, `download_buttons` (stories), `full_screen_stories` (nova,
ligada por padrão, no menu Stories). `download_button_posts` estava **desligada** em três dos quatro relatórios do usuário: confira antes
de investigar.

O relatório de saúde ganhou a seção **DOWNLOAD BUTTONS**: o motivo da última tentativa em posts e Reels e a escala usada no story.
Peça essa seção primeiro quando algo não aparecer.

## 5. Achados sobre o Instagram

### 5.1 Barra de ações do post

A linha tem tipo `compose_media_ufi` ou `litho_media_ufi` (`getViewTypeName(int)` do binder). No 460 ela pode ser:

1. `X.01Gu`, FrameLayout "StandaloneCompositionHost only accepts AndroidComposeView children" (454: `X.06xJ`);
2. `X.09Bj`, subclasse de `AbstractComposeView`;
3. `androidx.compose.ui.platform.ComposeView`;
4. uma `LithoView`, **ainda sem suporte**: o relatório mostra `unknown bar <classe>`.

Os binders são achados pelas strings `FeedItemBinderGroup.bindView: ` e `FeedFullHeightMediaBinderGroup.bindView: ` (460: `X.03xE`,
`X.03xe`; 454: `X.05rM`, `X.05rW`). Uma `AbstractComposeView` só aceita outra view enquanto um booleano privado dela está ligado;
`addTo` testa cada booleano e desfaz. Ela só mede e posiciona o filho 0, então o nosso botão é medido e posicionado à mão.

Mensagens do relatório: `no post in the row` (a mídia está mais fundo no modelo; veja `mediaIn`), `refused the button` (o booleano
não serviu), `no room in` (`placeBySave` não achou espaço livre à esquerda de Salvar).

### 5.2 Visualizador de story

```
página (IgFrameLayout)
  LinearLayout reel_viewer_content_layout
    reel_viewer_tall_android_top_bar_stub          espaço preto de cima
    ReelViewGroup reel_view_group
      RoundedCornerFrameLayout reel_viewer_media_layout   corta pelos cantos: setCornerRadius(0)
        reel_viewer_media_container                imagem ou vídeo      <- escala
        reel_sticker_overlay_container             figurinhas           <- mesma escala
        reel_viewer_top_shadow
        reel_viewer_header_container > reel_viewer_header > ... > reel_header_extras_container (horizontal)
            header_menu_button, header_close_button
        reel_viewer_bottom_shadow
      layout_reel_item_toolbar                     desenhado depois da mídia, então já fica na frente
        viewer_reel_item_toolbar_container > message_composer_container + toolbar_buttons_container
        self_reel_item_toolbar_container           story próprio
```

O Instagram dimensiona a mídia em 9:16 (utilitário com a string
`ReelViewerMediaAspectRatioUtil.maybeAdjustLayoutBasedOnAspectRatio`; 460 `X.02E6`, 454 `X.0CQP`). Numa tela 1080x2340 a escala é
1,219 e corta cerca de 9% de cada lado. Pontos a conferir no aparelho:

- faixa preta restante em cima ou embaixo: algum ancestral ainda corta, ou a barra do sistema é pintada por cima;
- figurinha perto da borda cortada, ou toque desalinhado nela;
- animação de abrir, fechar e trocar de story; segurar para esconder a interface;
- legibilidade da barra de resposta sobre imagem clara (material `GlassLook.VIDEO_MATERIAL`).

`EdgeToEdgeHook` também mexe em story quando ligado (`storyToolbar`, `StoryInsets`). O usuário usa desligado; a combinação não foi testada.

### 5.3 Coluna do Reels

`clips_ufi_component` é Litho. Itens: `like_button`, `clips_ufi_comments_button`, `clips_ufi_share_button`,
`clips_action_bar_save_button`, `clips_ufi_more_button_component` ou `clips_ufi_more_button`. Os contadores são desenhados sem view
própria: por isso a coluna inteira se move, e não os itens de cima um a um.

### 5.4 Ler os layouts do Instagram

O APK guarda os layouts compilados em `assets/layouts.bin.spo` (cabeçalho seguido de XZ); jadx e apktool não mostram. Use:

```bash
aapt2 dump resources base.apk > res.txt
python3 tools/ig-layouts/ig_layouts.py base.apk res.txt reel_viewer_header
```

## 6. Pendências, por prioridade

1. Receber o retorno do usuário sobre a seção 4 e corrigir a partir do relatório de saúde.
2. Suporte à `LithoView` como barra de ações, só se o relatório mostrar que o aparelho dele recebe essa variante.
3. Ainda sem confirmação do usuário, de rodadas anteriores: bolhas cinza no chat, barras de vidro fixas ao rolar o feed e o perfil,
   backup completo criptografado e a restauração.
4. `DisableDoubleTapLikeHook.installReelsLikeAction` registrou erro três vezes num relatório antigo; não investigado.
5. Outras lacunas: `docs/remaining-fork-improvements.md`, `docs/settings-parity.md` e `docs/COMPATIBILITY_MATRIX.md`.

Leia também `docs/DIRECT_STABILIZATION.md` e `docs/MEDIA_LIBRARY_HANDOFF.md` antes de mexer em Direct ou na Central de mídia.
