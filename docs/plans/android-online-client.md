# Cliente da API no Android

O que os widgets, o painel rápido e a configuração dos atalhos usam para falar com
o Rails. As páginas do app não passam por aqui: elas são as da PWA
([casca híbrida](android-hybrid-shell.md)). Formato das mensagens:
[contrato da API v1](android-sync-contract-v1.md).

O servidor é a fonte da verdade. Não há fila nem banco local, e nada é guardado
para enviar depois.

## `OnlineRepository`

```
Widget ou painel ──execute(ação)──▶ OnlineRepository ──POST /api/v1/commands──▶ Rails
       ▲                                 │ UUID novo por ação; retenta só falha de rede,
       │                                 │ com o mesmo corpo (até 3 tentativas)
       └──── state ◀── GET /api/v1/snapshot ◀── quando alguém pede · após toda resposta
```

- `state` é o último snapshot lido: `Loading`, `Ready(snapshot, problem?)` ou
  `Failed(problem)`. Se uma releitura falha, a lista fica e `problem` avisa que
  pode estar desatualizada.
- `refresh()` lê o snapshot. Pedidos que chegam durante uma leitura compartilham a
  seguinte. 401/403 chama `HouseAccess.reportUnauthorized`.
- `execute(action)` monta o documento a partir do último snapshot e envia. Falha de
  rede é retentada com os **mesmos bytes**, e o servidor responde `duplicate` a um
  UUID que já tem: resposta perdida nunca aplica duas vezes. 5xx, 429, TLS e
  resposta ilegível não são retentados.
- **Recibo confirmado:** o estado de um item que o servidor confirmou fica em
  memória por cima de um snapshot mais antigo, até chegar um que o alcance.
- **Conexões:** `HttpExchange` reaproveita a conexão entre comando e releitura.

`AccessGraph.onlineRepository(context)` cria um por processo.

## Resultados

| Resultado | Quando |
| --- | --- |
| `Success(receipt)` | `applied`, `noop` ou `duplicate` |
| `Refused(code)` | o servidor recusou, com o código do contrato |
| `Invalid(reason)` | a ação não faz sentido para a lista atual; nada é enviado |
| `Offline` | sem rede depois das tentativas |
| `ServerUnavailable` | 5xx, 429, TLS ou resposta ilegível |
| `NoAccess` | credencial ausente ou recusada |

Os textos estão em `OnlineMessages`. Sem sucesso, o que foi digitado fica, e repetir
a ação é o único reenvio.

## Ações

| Ação | Comando | Quem usa |
| --- | --- | --- |
| `AddItems` | `add_items` | painel rápido |
| `RemoveItem` | `remove_item` | "Desfazer" do painel rápido, só do nome que ele criou |
| `SetItemState`, `UndoItemState` | `set_item_state`, `undo_item_state` | widget da lista |
| `AddHabituals` | `add_habituals` | widget de atalhos |

Para criar outra, implemente `OnlineAction` e devolva `ActionPlan.Send` ou
`ActionPlan.Invalid`. Precondições vêm de `context.snapshot`. O comando também
precisa existir em `SyncCommandProcessor::EXECUTORS`. Teste com `FakeHouse`.

`PdfClient` baixa `/api/v1/list.pdf` e `PdfShare` o compartilha por uma URI
temporária, restrita a `cache/list_exports`.

## Testes

- JVM: `OnlineRepositoryTest`, `ConfirmedMarkTest`, `HttpExchangeReuseTest`,
  `ReusedConnectionMarkTest`, `MarkLatencyTest`.
- Rails real: `script/android_rails_transport_check` (JVM) e
  `script/android_rails_online_check` (emulador, dois aparelhos).
