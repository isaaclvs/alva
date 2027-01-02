# Envio de comandos no Android

Uma tentativa de enviar um comando: `POST /api/v1/commands` com a credencial `sync`
e um recibo validado de volta. Código no pacote `sync`: `CommandTransport`,
`HttpCommandTransport` e `CommandReceipt`. Quem decide repetir e reler a lista é o
[`OnlineRepository`](android-online-client.md).

| `CommandOutcome` | Quando |
| --- | --- |
| `Receipt` | 200 com resultado válido **deste** comando: `applied`, `noop`, `duplicate`, `conflict`, `rejected` ou `blocked` |
| `Transient` | rede, timeout, TLS, 5xx, 429 (`retryAfterSeconds`) |
| `Unauthorized` | 401/403 |
| `Refused` | 422 e outros 4xx na requisição inteira, ou documento acima do limite; sem efeito no servidor |
| `Invalid` | resposta que não bate com o contrato; não confirma nada |

HTTP 200 não é sucesso: o `status` do resultado é que decide.

- **Uma requisição por tentativa.** O corpo vai com tamanho fixo, o que impede a
  pilha HTTP de reenviar o POST em silêncio quando a resposta se perde.
- **Recibo validado:** um único resultado, `id` igual ao enviado, `status`
  conhecido, `revision` coerente e corpo completo.
- **Segurança:** só https (ou loopback na debug), sem seguir redirects, limites de
  corpo (256 KiB no envio, 1 MiB na resposta), timeouts e nenhum segredo em logs,
  exceções ou mensagens.

## Testes

- JVM: `HttpCommandTransportTest` e `CommandReceiptParserTest`, contra um servidor
  HTTP controlado.
- Rails real: `script/android_rails_transport_check` sobe um Rails isolado e roda
  `RailsCommandTransportTest` e `RailsSnapshotTransportTest`: reenvio, resposta
  perdida depois do commit, conflito, rejeição e credenciais recusadas. No CI é o
  job `android-rails-transport`.
