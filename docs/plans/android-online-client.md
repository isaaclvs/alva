# Cliente online do Android (#94)

Acompanhamento: **#92**. Plano geral: [android-online-parity.md](android-online-parity.md).

O app nativo (variante debug) fala com o Rails como a PWA: **o servidor é a fonte
da verdade**. Não há Room na lista, fila, projeção nem resolução de conflito no
aparelho; nada é guardado para enviar depois. O código offline (Room, fila,
`SyncCycle`, `ConflictResolver`, painel de revisão) continua no repositório,
desligado da interface, e não deve ser ampliado.

## `OnlineRepository` (`android/app/src/debug/.../online`)

```
Tela ──execute(ação)──▶ OnlineRepository ──POST /api/v1/commands──▶ Rails
  ▲                           │  UUID novo por ação; retenta só falha de rede,
  │                           │  com o mesmo corpo (até 3 tentativas)
  └──── state ◀── GET /api/v1/snapshot ◀── ao abrir/retomar · sinal do ActionCable · após toda resposta
```

- `state: StateFlow<OnlineState>`: `Loading`; `Ready(snapshot, problem?)` com o
  snapshot inteiro do servidor (itens vivos, categorias, catálogo, habituais,
  arquivados, compras); `Failed(problem)` quando a primeira leitura falha.
  `OnlineProblem` traz o texto em português (sem rede, servidor indisponível,
  sem acesso, resposta inesperada). Se uma releitura falha, a lista que está na
  tela fica e `problem` avisa que pode estar desatualizada.
- `refresh()`: lê o snapshot (`HttpSnapshotTransport` + `SnapshotParser`).
  Pedidos que chegam durante uma leitura compartilham a seguinte, então uma
  rajada de sinais é uma leitura só. 401/403 chama `HouseAccess.reportUnauthorized`
  e o app oferece reconectar.
- `requestInvalidation()`: o `ForegroundInvalidation` (ActionCable) chama
  `refresh()`. Abrir/retomar a tela também.
- `suspend execute(action): ActionResult`: gera o UUID do comando, pede o
  documento à ação (a partir do **último snapshot**: `observed_revision`,
  `lock_version`, `revives`) e envia com `HttpCommandTransport`. Falha de rede
  ou timeout é retentada com os **mesmos bytes** (o servidor responde
  `duplicate` a um UUID que já guarda, então resposta perdida não duplica).
  5xx, 429, TLS e resposta ilegível não são retentados. Depois de **qualquer
  resposta** o snapshot é lido de novo; sem resposta (sem rede) não se tenta ler.

## Resultados (`ActionResult`)

| Resultado | Quando | Mensagem (`OnlineMessages`) |
| --- | --- | --- |
| `Success(receipt)` | `applied`, `noop` ou `duplicate` | — (ex.: `addedItems()` → "3 itens adicionados · Leite já estava na lista") |
| `Refused(code)` | `conflict`/`rejected`/`blocked` ou 4xx do envelope, com o código do contrato | "A lista mudou em outro aparelho…", "Este item não está mais na lista." |
| `Invalid(reason)` | a ação não faz sentido para a lista atual; nada é enviado | "Digite pelo menos um item." |
| `Offline` | sem rede depois das tentativas | "Sem conexão com o servidor. Nada foi salvo." |
| `ServerUnavailable` | 5xx, 429, TLS, resposta ilegível | "O servidor não está disponível agora…" |
| `NoAccess` | credencial ausente ou recusada | "Sem acesso à casa. Reconecte pelo menu ⋯." |

Nos resultados que não são sucesso a tela mantém o texto digitado e o estado
anterior: repetir a ação é o único reenvio.

### Recibo confirmado e conexões reaproveitadas

- **Recibo confirmado.** O recibo de `set_item_state` e `undo_item_state` traz o item
  como o servidor o deixou (`status`, `purchased_at`, `lock_version`). O repositório o
  guarda **só em memória** e o põe por cima de qualquer snapshot cujo `lock_version`
  desse item seja mais antigo, então uma releitura que falha, ou que foi lida antes do
  comando, não tira a marcação confirmada da tela. O primeiro snapshot com versão igual
  ou maior a substitui; item que saiu da lista o descarta; resposta que não foi
  sucesso nada confirma; `forget()` esquece tudo. Nada é persistido nem reenviado.
- **Conexões.** `HttpExchange` não manda mais `Connection: close` nem faz
  `disconnect()` depois de uma resposta lida por inteiro: comando e releitura usam a
  mesma conexão (cada conexão nova ao Atlas custa TCP + TLS). Uma chamada continua
  sendo uma requisição no fio (corpo de tamanho fixo); conexão que o servidor fechou
  ou resposta perdida numa conexão reaproveitada é falha de rede, e o repositório
  reenvia o **mesmo documento** com o mesmo UUID (o servidor responde `duplicate`).
  Se a conexão ficou ociosa além do limite do servidor, a marcação seguinte paga um
  handshake novo.

## Ações cobertas hoje

- `AddItems` (`add_items`): nomes já separados (`AddItems.fromText` divide como o
  Rails: vírgula, ponto e vírgula, quebra de linha; até 30). Um nome que casa com
  um item **comprado** e nenhum pendente vai com `revives` (o item visto e seu
  `lock_version`), porque o servidor só traz uma compra de volta assim. O
  resto — categoria, duplicado — é decisão do servidor.
- `SetItemState` (`set_item_state`): estado desejado (nunca toggle) com o
  `lock_version` que o snapshot mostrou.

- `UndoItemState` (`undo_item_state`, #98): o "Desfazer" do toast depois de marcar
  ou desmarcar. Leva o **estado a restaurar** (o que o aparelho viu antes: status e
  instante original da compra) e, como precondição, o `lock_version` que a marcação
  deixou, lido de `data.item` do recibo do `set_item_state` (`CommandReceipt.markedItem()`).
  Só vale enquanto nada mexeu no item depois; senão o servidor recusa
  (`precondition_failed`) e a tela avisa que a lista mudou. O prazo de ~5 s é do
  toast, não do servidor.

- `RemoveItem`/`UndoRemove` (`remove_item`, `undo_remove`, #99): a Lista e, desde a
  #144, o "×" de "Acabou de adicionar" e o Desfazer do painel rápido. Removem com o
  `lock_version` observado; desfazem pelo `depends_on` do recibo do `remove_item`,
  porque os atributos vêm só do ledger do servidor. A Adicionar guarda a linha e o
  toast do host devolve a linha; o painel rápido só oferece o Desfazer de um nome
  que ele **criou** (um revivido é um comprado de volta e não é desfeito).

## Sugestão de nomes ao digitar (#156)

A web oferece os nomes de `NameSuggestions` (`app/services/name_suggestions.rb`) com a mesma regra abaixo, em
`name_suggestions_controller.js`. Eles vêm num `<datalist>` que não é ligado ao campo: dentro do app híbrido, o Android
abre um `<datalist>` ligado como um menu sobre a tela inteira, com todos os nomes. A lista é
todo nome já escrito pela casa, de qualquer status (o arquivado conta como histórico),
mais o dicionário, um por nome normalizado, com a grafia da casa ganhando da do
dicionário e a mais recente ganhando das antigas, ordenados sem acento nem caixa.

O Android não pede nada novo ao servidor: `ServerSnapshot.suggestionNames()` monta
essa mesma lista com o que o snapshot já traz (`list_items`, `archived_items` e
`catalog_items`). `NameSuggestions` (em `data/matching`, ao lado de `DuplicateHint`)
filtra pelo nome que está sendo digitado — o último segmento separado por vírgula,
ponto e vírgula ou linha, como `ItemNameSplitter` — comparando `TextNormalizer.plain`.
É prefixo, como o dropdown do navegador: um nome digitado por inteiro não aparece, e
os nomes anteriores à vírgula não são remexidos. Até 5 sugestões (as que cabem acima
do campo), em `AddScreen`, cada uma com 48dp de toque.

Tocar na sugestão **completa** o campo (não adiciona): o nome anterior à vírgula fica
como estava, o campo mantém o foco e a pessoa envia ou continua digitando. A dica de
duplicado e "Acabou de adicionar" seguem iguais — a sugestão só ajuda a não criar
grafias diferentes do mesmo item.

## Desfazer adição (#144)

A Adicionar mostra um "×" em cada linha que o último add **criou**; um revivido
fica sem ele (removê-lo apagaria histórico, não o add). O comando e o desfazer
são os mesmos da Lista: `remove_item` e, no toast do host, `undo_remove` com o
`depends_on` do recibo. A resposta HTTP da remoção tira a linha de
"Acabou de adicionar"; o Desfazer a põe de volta antes da releitura. No Rails o
mesmo caminho é `ListItemsController#destroy`/`#restore` com `from=recent` e o
toast levando `from=recent` para a linha voltar.

O painel rápido confirma com a categoria que o servidor escolheu ("Leite
adicionado em Laticínios", a frase da PWA) e mantém o Desfazer por
`QuickPanelModel.UNDO_MILLIS` (3 s); desfazer volta ao campo vazio, para o nome
certo, e não trava o fechamento automático. Um lote de vários nomes só mostra o
resumo (as linhas têm o "×" na Adicionar).

## Habituais (#105)

`CreateHabitual`, `RemoveHabitual` e `AddHabituals` usam os comandos existentes do
Rails. A seleção manda UUIDs, sem o limite de 30 do campo de texto; adicionar
todos manda `all: true`, deixando o servidor decidir nomes, duplicados e revives.
Remover um habitual nunca remove o item da lista.

`HabitualPanelState`, mantido em `AddScreenState`, conserva rascunho, painel e
seleções sobreviventes durante releituras e navegação. O saver conserva esses
campos na recriação da Activity. Mensagens vêm somente do resultado local da
ação; adicionar habituais não preenche “Acabou de adicionar”.

## Histórico de compras (#159)

`HistoryScreen` (menu ⋯ → "Compras") é somente leitura: mostra o que cada "Compra
feita" arquivou, uma página por mês, mais recentes primeiro.

- **Leitura.** `HistoryTransport`/`HttpHistoryTransport` buscam
  `GET /api/v1/history?month=YYYY-MM` com a credencial `sync`; `HistoryParser` é
  estrito (corpo que não é o documento é rejeitado inteiro; campos extras são
  ignorados). `OnlineRepository.history(month)` é separado de `state`: histórico
  que falha nunca tira a lista da tela, e um mês sem viagem cai no mais recente.
- **Repetir a compra.** `OnlineRepository.readdHistory(trip)` usa o comando
  `add_items` que já existia, em lotes de 30 nomes — nenhum comando novo, então o
  APK 2.0.4 continua funcionando. `HistoryReadd.Done` traz os resultados por
  nome; `HistoryReadd.Failed` para no primeiro lote que não passou e mantém os
  nomes que já entraram.
- **Tela.** `HistoryScreenState` guarda a página, o mês, o erro e a viagem em
  andamento; `forget()` faz a próxima abertura reler o mês mais recente. As datas
  usam o relógio do aparelho (`HistoryDate`), o mesmo da casa. O resumo do
  "Adicionar tudo de novo" (`OnlineMessages.added`) cai na linha de feedback do
  Adicionar (`AddScreenState.notice`), igual ao de um add pelo campo.

## Como estender (#97–#109)

1. Crie uma classe que implemente `OnlineAction` (em `OnlineActions.kt` ou num
   arquivo novo do pacote). `plan(context)` devolve `ActionPlan.Send(documento)`
   — use `context.document(type, payload, preconditions)`, `context.snapshot` e
   `context.newId()` — ou `ActionPlan.Invalid(motivo)` sem enviar nada.
2. Precondições (`lock_version`, `dictionary_revision`, `trip_public_id`…) vêm do
   `context.snapshot`, nunca de estado guardado no aparelho.
3. Se precisar de um motivo novo de recusa local, acrescente-o a `InvalidAction`
   e o texto em `OnlineMessages`; códigos novos do servidor entram em
   `OnlineMessages.failure`.
4. O repositório, as tentativas, o recarregamento e os resultados não mudam.
   Para ler o resultado de uma ação, faça como `CommandReceipt.addedItems()`:
   uma função de extensão sobre o `receipt.dataJson`.
5. Teste com `FakeHouse` (servidor em memória com o ledger de idempotência, em
   `sharedTest`) e acrescente o cenário a `OnlineRailsConvergenceTest`.

## Ligação com a interface

`AccessGraph.onlineRepository(context)` cria um por processo com
`HttpSnapshotTransport` e `HttpCommandTransport` sobre `BuildConfig.SERVER_URL`
e a credencial do `HouseAccess`. `MainActivity` passa o repositório e o
`ForegroundInvalidation` a `ShoppingScreens`, que não mostra mais o painel de
sincronização nem o de revisão de conflitos. Ao conectar a casa não se agenda
mais o `SyncWorker`; o `AccessGraph` ainda o monta para os testes do offline.

## Telas (#98)

`ShoppingScreens` é só a casca: estado do repositório, ciclo de vida (reler ao
retomar, sinal ao vivo), cabeçalho da marca, a navegação inferior (`BottomNavigation`:
cápsula flutuante, ver abaixo) e o host do toast (`ToastMessage`,
~5 s, só no aparelho que agiu porque nasce do resultado da própria ação, nunca do
snapshot). A tela Lista vive em `ui/ListScreen.kt` (agrupamento e ordem da PWA em
`ListGroups`); ela já deixa os pontos de extensão das próximas issues: `headerActions`
(busca #101, menu ⋯ #109), `afterSummary` ("Iniciar compras" #102, painel de busca) e o
`trailing` de `ListRow` (lápis #100, remover/swipe #99). Novos toasts (remover, compra
feita) reutilizam `ToastMessage`.

As operações da Lista (marcar, remover, corrigir, finalizar compra) e o que a tela mostra
enquanto elas voam (`busy`, dica "enviando" de `pendingMarks`, `finishing`) ficam em
`ListActions` (`ui/ListActions.kt`), hospedado em `ShoppingScreens` com o scope e o
`EditItemState` do host, como `AddScreenState`. A aba Lista só compõe quando aberta; se as
operações vivessem nela, trocar para Adicionar antes da resposta cancelaria o envio, perderia
recibo e desfazer, e voltar à lista liberaria o mesmo comando de novo. Com o estado no host, a
resposta chega com qualquer aba aberta (toast, mensagem de erro, fechar ou manter o rascunho de
edição) e a linha volta ocupada se a resposta ainda não veio. Fora de escopo: rotação e morte do
processo (o estado é só em memória).

## Erros dispensáveis e aviso de envio lento (#146)

A linha de erro do host (`feedback` em `ShoppingScreens`) nunca era limpa: uma falha
atravessava as duas abas até outra falha ou uma ação de menu bem-sucedida. Agora ela é
`FeedbackState` (`ui/Feedback.kt`), com uma `FeedbackMessage` só por vez (a mais nova):

- **Como some.** "Fechar" (sempre presente), o começo de qualquer ação seguinte (marcar,
  remover, adicionar, salvar edição, um item do menu), o sucesso de uma ação, e sozinha depois
  de `FEEDBACK_MILLIS` (8 s). O auto-hide carrega o `id` da mensagem, então nunca tira uma
  mais nova que chegou depois. Trocar de aba não limpa: uma marcação enviada da Lista pode
  responder com o Adicionar aberto, e a falha dela precisa estar lá quando a pessoa volta.
- **Como aparece.** `NoticeCard`: faixa `surface-2` com borda de 1dp (a linguagem do toast
  de Desfazer), o `!` no token do tom (`danger` para uma ação que falhou, `warn` para a
  lista possivelmente desatualizada) e a mensagem em `ink`, legível nos dois temas (na PWA
  era `text-danger` direto sobre o conteúdo). As ações ficam embaixo, com 48dp de toque.
  "Tentar de novo" existe quando a ação pode ser repetida (marcar, remover, finalizar
  compra, menu), sempre a partir da lista que a releitura da própria falha já trouxe.
- **A linha do Adicionar fica como está.** `#feedback` sob o campo continua sendo o
  resultado do último add (`AddFeedback`, com os tons accent/warn/danger da PWA); o card do
  host usa o tag `feedback-message`, para os dois não se confundirem quando uma marcação
  responde com o Adicionar aberto.
- **Envio lento.** O transporte espera até 10 s para conectar e 30 s pela resposta, com
  duas retentativas, e a tela não dizia nada. Depois de `SLOW_COMMAND_MILLIS` (2,5 s) com
  alguma operação em voo (marcar, remover, corrigir, finalizar, adicionar, habituais, menu),
  a área de avisos mostra "Ainda enviando…" (`sending-hint`); a resposta tira a dica. O
  aviso é do host: aparece na aba aberta e sobrevive à troca de aba.
- Testes: `FeedbackStateTest` (JVM: o mais novo vence, o auto-hide do antigo não derruba o
  novo, a repetição fica guardada) e, em `ShoppingScreensTest`, fechar, limpar na ação
  seguinte, sumir sozinho, repetir a marcação recusada e a dica de envio lento nas duas abas.

## Navegação flutuante

Decisão do usuário (14/11/2026), a partir de três protótipos descartáveis: a variante **A, cápsula
única**. O Android deixa a barra retangular de largura total e passa a ter uma cápsula que flutua sobre o
canvas, com as duas abas lado a lado (ícone e texto, contador de pendentes em Lista). A PWA não muda.

- `BottomNavigation` (`ShellComponents.kt`) fica no `bottomBar` do `Scaffold` e **não pinta fundo**: a
  cápsula (`surface`, borda `line` de 1dp, raio 26dp, padding interno 6dp, sombra discreta) tem 16dp de
  canvas de cada lado e 8dp acima da área de gestos/3 botões; largura máxima de 448dp, centrada. Como está no
  slot do Scaffold, o conteúdo (Adicionar, Lista, notices) e o toast terminam acima dela e acima do teclado
  (`imePadding`); nada rola por baixo da cápsula. Geometria em `FloatingNavigation`.
- A aba atual é uma pílula (raio 21dp) em `accentSoft`, com texto e ícone em `accent` (rosa) ou `accentStrong`
  (verde-água), como antes; as outras ficam em `inkFaint`. Nunito Sans 14sp; funciona nas quatro paletas.
- Cada aba tem no mínimo 48dp de altura e cresce com a fonte ampliada (`IntrinsicSize.Min` mantém as duas
  iguais); o rótulo é de uma linha. A cápsula respeita as laterais de cutout e a barra de navegação.
- Semântica preservada: `nav-add`/`nav-list` (`Role.Tab`, `selected`), `list-counter` com "N pendentes", e
  o grupo `bottom-navigation` (`selectableGroup`). Escolher a aba grava a preferência como antes.
- O toast de Desfazer nasce no host, dentro da área do conteúdo, 12dp acima da cápsula; no modo compras, fica 12dp acima da altura medida do rodapé
  (Compra feita, busca e filtros). O modo compras continua sem navegação: a cápsula não é composta.
- Testes: `FloatingNavigationTest` (semântica, contador, alvos de 48dp com fonte 1× e 2×, cápsula flutuando
  com canvas nas laterais e abaixo, conteúdo e Desfazer acima dela, modo compras sem cápsula).

## Modo compras (#102)

`ShoppingMode` lê a preferência local de 24 horas antes de compor as telas e a
revalida ao retomar. O modo força a Lista, esconde navegação, personalização,
edição e swipe; a saída limpa filtros. O cabeçalho é compacto: "Sair das compras"
fica ao lado do título, não numa linha própria abaixo do resumo.

Os comprados saem do caminho: entrar no modo (ou retomá-lo depois de reabrir)
deixa "Só pendentes" ligado, e o rodapé mostra um chip "Mostrar comprados (N)"
que os traz de volta com um toque. O filtro só esconde linhas; contadores,
progresso e cabeçalhos de categoria continuam vindo do snapshot inteiro (uma
seção toda comprada ainda diz "tudo pego"), e uma busca reduz as seções aos
matches.

O rodapé fixo é uma única linha: lupa, chip dos comprados e "Compra feita". A
busca não ocupa espaço enquanto ninguém procura — a lupa abre o campo sob
demanda (com foco) e o fecha de novo; com query ativa a lupa fica no accent.
`LocalView.keepScreenOn` mantém a tela acesa enquanto o modo está ativo;
marcações aceitas no aparelho pedem feedback háptico pela API do Android.
Medido no emulador (medium_phone, 683dp de conteúdo): o rodapé do modo compras
caiu de ~225dp para ~60dp, com o campo de busca fechado.
O modo não envia comandos nem finaliza uma compra; a finalização é a #103.

## Finalizar e desfazer compra (#103)

`FinishShopping` recebe os itens observados na tela e envia somente os comprados,
com UUID e versão. Se qualquer um mudou, o Rails recusa o lote inteiro. O recibo
fornece o UUID da viagem para `UndoShopping`; o servidor verifica que ela ainda
é a mais recente. Pendentes e compras posteriores à observação são preservados.

“Compra feita” aparece no fim da lista normal e acima da busca no modo compras,
somente com comprados. Durante o envio fica desabilitado; sucesso gera o toast
local “Compra guardada no histórico” com Desfazer, sem mudar o modo compras.

## Menu e preferências (#109)

`DevicePreferencesStore` usa Preferences DataStore para tema, cor e última tela.
`MainActivity` aguarda a primeira leitura antes de desenhar; a paleta também
atualiza as barras do sistema. Navegar grava a tela escolhida, enquanto o modo
compras apenas força a Lista e preserva essa escolha. Sair limpa o acesso local,
sem apagar as preferências.

`PdfClient` faz `GET /api/v1/list.pdf` com bearer de sync, sem redirecionamentos,
com limite de 8 MiB e validação do cabeçalho PDF. 401/403 invalida o acesso;
erros não expõem corpos do servidor. `PdfShare` grava um arquivo temporário em
`cache/list_exports` e oferece compartilhar ou abrir com uma URI `content://`
e permissão de leitura. A extensão do FileProvider fica só no debug, restrita a
esse diretório; outros arquivos de cache não são compartilhados. Arquivos de
exportação com mais de um dia são limpos ao preparar o próximo PDF.

## Widgets e painel rápido

O app nativo oferece Adicionar rápido, Lista de compras e Atalhos de casa.
Desenho e regras: [android-widgets.md](android-widgets.md).

`QuickAddWidgetProvider` e `QuickAddActivity` preservam os nomes dos componentes
para manter widgets instalados funcionando. O painel usa tema, cor e Nunito
Sans do app. `QuickPanelModel` conserva envio durante recriação e o rascunho
no SavedStateHandle, sem fila nem comando persistido. Sucesso fecha após
1,5 s; falha conserva texto. Sem acesso, oferece abrir o app principal.

Os novos widgets reutilizam `OnlineRepository` e as ações existentes. O cache
de apresentação fica fora de backup e nunca é usado como fila. A lista envia
a versão observada na linha, e Desfazer usa a versão devolvida pelo recibo.
Atalhos guardam título, seleção e ordem por instância, sem outro cadastro de
habituais. Atualizações locais redesenham todos os widgets; atualização manual
e periódica complementam a leitura, sem prometer tempo real em segundo plano.

## Validação

- JVM: `OnlineRepositoryTest` (servidor falso: leitura, rede caindo, resposta
  perdida que não duplica, recusa, 5xx, sem acesso, revive).
  `ConfirmedMarkTest` (recibo confirmado versus releitura que falha, velha ou
  concorrente), `HttpExchangeReuseTest` e `ReusedConnectionMarkTest` (reuso real,
  conexão velha, resposta perdida, UUID idempotente) e `MarkLatencyTest`
  (latência **simulada** por proxy a RTT 100 ms: marcação com a conexão aberta
  634 → ~230 ms; primeira marcação ao abrir ~900 → ~530 ms; não é medição em aparelho).
- Instrumentado: `FloatingNavigationTest` (cápsula de navegação) e `ShoppingScreensTest` (tela sobre o repositório: texto mantido
  sem rede, retomar e sinal ao vivo recarregam; a Lista: seções, "x/y", contador,
  marcar, toast e desfazer) e `MainActivityAccessTest`.
- Rails real: `script/android_rails_online_check` — dois "aparelhos"; A adiciona
  e marca, B vê; mesmo nome nos dois; marcação velha recusada; desfazer marcação
  (e desfazer recusado quando o outro aparelho mexeu); resposta perdida
  depois do commit retentada sem segundo efeito. Roda no CI junto do
  `android_rails_sync_check`.  Inclui resposta perdida numa conexão reaproveitada, contra o Rails real.
- Instrumentado: `HttpExchangeReuseOnDeviceTest` confirma na pilha HTTP do Android que
  três requisições compartilham uma conexão e que o cabeçalho antigo abria uma por requisição.
