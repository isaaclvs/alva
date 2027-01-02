# Acesso à casa no Android

Como o app guarda a senha da casa em forma de credencial e a usa sem pedi-la de
novo. Regras do servidor:
[contrato da API v1](android-sync-contract-v1.md#autenticação-e-autorização).
Código no pacote `access`, igual na debug e na release; `verifyVariants` confere as
regras de backup e de rede nas duas.

## Fluxo

| Momento | O que acontece | Senha |
| --- | --- | --- |
| Primeira configuração | `POST /api/v1/devices` com a senha → credencial `sync`; `GET /api/v1/snapshot` para ler `household.public_id`; vínculo da casa; credencial guardada | digitada uma vez, nunca guardada |
| Abrir o app depois | lê o cofre e [abre as páginas](android-hybrid-shell.md) | não |
| Credencial recusada (revogada, senha trocada) | o aparelho passa a `NeedsReconnect` | — |
| Reconexão | mesmo `POST`, com a senha **e** `previous_token` = segredo antigo; só a mesma casa | digitada de novo |

`HouseAccess` serializa as chamadas (dois toques não pareiam duas vezes). Quem
recebe 401/403 chama `reportUnauthorized(credential)`, e só a credencial **em uso** é
marcada: a resposta atrasada de uma antiga não derruba a nova.

## Credencial: Keystore, sem backup, sem senha

- `KeystoreCredentialVault` cifra um registro JSON com AES-256-GCM, chave
  **não exportável** no Android Keystore (`AndroidKeyStore`, sem autenticação do
  usuário, para o widget e o sync em segundo plano funcionarem com o aparelho
  bloqueado). IV novo por escrita, formato versionado, AAD fixo.
- O arquivo fica em `noBackupFilesDir` e é gravado de forma atômica
  (`AtomicFile`: arquivo temporário + fsync + rename).
- Leitura devolve `Empty`, `Found`, `Lost` (chave sumiu — reinstalação, restauração,
  Keystore limpo — ou arquivo adulterado/truncado: o segredo é irrecuperável) ou
  `Unavailable` (falha transitória). `Unavailable` **nunca** vira `Lost`: o app
  não cria uma identidade nova só porque o armazenamento falhou agora.
- A senha da casa não é entrada do cofre, do banco, do estado nem de logs. Só o
  campo da tela a recebe e ele é esvaziado ao enviar. `AccessCredential.toString()`
  mascara o token; nenhuma mensagem de erro, exceção ou texto da UI carrega
  segredo, código HTTP ou detalhe interno.
- O registro guarda `active`, `pending` e `needs_reconnect` (abaixo).

### Backup

O cofre (`no_backup/`) e as preferências cifradas do widget da 1.x ficam fora do
backup e da transferência entre aparelhos. Uma restauração abre pedindo a senha:
mesmo que o arquivo do cofre viesse junto, ele não decifra sem a chave do Keystore
daquele aparelho e lê como `Lost`.

## Vínculo com a casa

`DeviceHouseholdBinding` guarda o `public_id` da primeira casa e recusa outra, sem
alterar nada. Se o servidor é de outra casa, a credencial recém-emitida é
descartada e a anterior é mantida.

## Reautorização sem perder a identidade

A linhagem do servidor (`lineage_id`) só continua se o pedido traz o segredo
anterior como `previous_token`. Por isso:

1. O segredo antigo (`active`) **permanece** no cofre, marcado `needs_reconnect`,
   até a nova credencial estar guardada **e** a casa confirmada.
2. A credencial nova é gravada como `pending` **antes** de identificar a casa
   (o servidor não a mostra de novo). Se a identificação falha, a próxima tentativa
   termina com ela, sem novo pareamento (que tem limite de 5 por 15 minutos).
3. Resposta perdida depois do commit no servidor: o aparelho só tem o segredo
   antigo, reenvia o mesmo `previous_token` e a nova credencial herda a mesma
   linhagem (o aparelho órfão do pareamento perdido fica na mesma linhagem).
4. `pending` recusado (401) ainda serve de `previous_token`: é da linhagem.
5. `invalid_previous_token` (o servidor não conhece o segredo) é mostrado como erro;
   o cliente **não** cai em silêncio para uma identidade nova.

Limite assumido (igual ao contrato): se o Keystore foi apagado e o segredo antigo se
perdeu (`Lost`), só é possível uma linhagem nova.

## Rede

`ServerEndpoint` só aceita `https` (host qualquer) ou `http` para o loopback do
próprio aparelho (`localhost`, `127.0.0.1`, `::1`), sem usuário, caminho ou
consulta. O TLS nunca é afrouxado: não há `TrustManager`/`HostnameVerifier`
próprio. Redirecionamentos **não** são seguidos (levariam a senha a outro host).
`network_security_config` (debug) libera texto claro somente para `127.0.0.1` e
`localhost` — como o emulador chega a um Rails local via `adb reverse` e como os
testes falam com o servidor de teste. O endereço vem de `BuildConfig.SERVER_URL`
(padrão `https://atlas.taild80ca0.ts.net`; `-PalvaServerUrl=http://127.0.0.1:3000`
para um Rails local).

## Testes

- Cenários compartilhados (`HouseAccessScenarios`), executados contra um servidor
  HTTP em loopback (`FakeAlvaServer`) na JVM, com armazenamento em memória, e no
  emulador, com o Keystore real.
- Instrumentados: cofre no Keystore, varredura dos arquivos do app atrás da senha e
  do token, e as regras de backup e rede do manifesto instalado.
