# Histórico de compras (somente leitura)

Implementado na **#159**. Decisão do dono em 18/11/2026: o item saiu de fora de
escopo e entrou na PWA. O app mostra essa mesma página.

## O que já existia

Cada "Compra feita" cria uma `ShoppingTrip` e arquiva nela os itens comprados
(`Household#finish_shopping!`). Os dados sempre existiram: `ShoppingTrip
has_many :list_items`, e `ListItem.on_list` / `ListItem.archived` já separam a
lista viva do histórico. Só faltava a visualização.

## A leitura (`ShoppingHistory`)

`app/services/shopping_history.rb` é a única leitura do histórico.

- **Uma página por mês.** O mês de uma viagem é o mês do `finished_at` no
  relógio da casa (America/Sao_Paulo), não em UTC: uma compra feita às 22:30 do
  dia 31 pertence àquela noite, mesmo que em UTC já seja dia 1. Por isso o
  agrupamento acontece em Ruby (`in_time_zone`), não em SQL (`strftime` agruparia
  em UTC).
- `Page` traz o `month` pedido (ou o mais recente com viagem), `months` (todos os
  meses com viagem, mais recentes primeiro, com a contagem de viagens) e as
  `trips` daquele mês, mais recentes primeiro. Um `month` sem viagem ou mal
  formado cai no mais recente, em vez de virar erro.
- `Trip` traz a viagem, `items_count` e os itens agrupados por categoria na mesma
  ordem da lista viva (`Household#list_items_by_category`): posição da categoria,
  itens sem categoria no fim, nome sem acento/caixa. `names` é o que
  "Adicionar tudo de novo" re-adiciona, na ordem da tela.

## PWA

- `GET /compras` (`ShoppingHistoryController#index`) renderiza a tela, com o link
  "Compras" no menu ⋯ das duas telas.
- Cada viagem é um `<details>` fechado com a data ("Quinta, 12 de novembro ·
  18:30") e o tamanho ("3 itens"). Aberto, mostra as categorias com o mesmo
  ícone da lista, os itens e o botão **Adicionar tudo de novo**.
- `POST /compras/:id/adicionar` pega os nomes da viagem e chama
  `Household#add_item_names` — o mesmo caminho do campo de adicionar e do painel
  de habituais, então duplicados, itens comprados que voltam e o broadcast único
  se comportam igual. O resumo (`ListItemsHelper#add_items_notice`) só aparece
  para o aparelho que agiu, em `#history_feedback`; a lista chega aos outros pelo
  broadcast.
- A tela é somente leitura: nada no histórico é editável, e não há gráficos.
- Alvos de toque da tela nova têm pelo menos 44 CSS px (cabeçalho, navegação de
  meses, resumo de cada viagem e o botão de repetir).

## Testes

`test/models/shopping_history_test.rb`,
`test/controllers/shopping_history_controller_test.rb` e
`test/system/shopping_history_test.rb`.
