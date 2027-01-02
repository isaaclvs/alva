# Casca híbrida do Android

Como o app abre as páginas do Rails ([ADR 0002](../adr/0002-android-hibrido-com-hotwire-native.md)).
Vale para o debug ("Alva Dev") e para o release, publicado em `/downloads` desde a 3.0.0.
Código em `android/app/src/online/java/net/ts/taild80ca0/atlas/twa/shell/`.

## Peças

| Peça | O que faz |
| --- | --- |
| `ShellActivity` | Decide entre as páginas, a tela de senha e o aviso de erro |
| `ShellWebFragment` | Uma página, sem a barra de título da biblioteca |
| `WebSession` | Troca a credencial do cofre pelo cookie (`POST /api/v1/web_session`) |
| `ShellRoute` | Reconhece os endereços que o app trata: login, "Sair" e PDF |
| `ShellPreferences` | Lê e grava os cookies que a PWA já usa (tema, cor, tela, modo compras) |

Não há pontes JavaScript: as páginas são as mesmas da PWA e não sabem que estão no app.

## Comportamento

- **Abrir:** com cookie guardado, a página abre direto e a sessão é renovada em segundo plano, o que
  estende os 30 dias e percebe um aparelho revogado. Sem cookie, a sessão é aberta antes.
- **Sessão vencida:** o servidor manda para `/entrar`, e o app abre outra sessão com a credencial e recarrega.
  Se uma sessão recém-aberta cair de novo no login, aparece um erro com "Tentar de novo", nunca um laço.
- **Sair:** para o app, o Rails redireciona a `/entrar?signed_out=1`. É essa marca que diferencia
  "Sair" de uma sessão vencida e faz o app esquecer a credencial.
- **PDF:** `/lista.pdf` é baixado pela credencial e compartilhado pelo Android.
- **Atalhos e widgets:** gravam os cookies `screen` e `shopping_mode` e recarregam.
- **Ao sair da tela:** tema e cor vão para os widgets, e a lista deles é atualizada.
- **Tema e cor:** a página troca os dois sem pedir nada ao servidor. O app observa os atributos do `<html>` e a
  barra de status acompanha na hora.
- **Ícone:** no release, o ícone entra por um `activity-alias` chamado `MainActivity`, o nome que ele tem desde a
  2.0. Com outro nome, a atualização poderia tirar da tela inicial o ícone que a pessoa colocou lá.
- **Vibração:** a página chama `navigator.vibrate`, e o web view só obedece porque o app declara a permissão `VIBRATE`.
- **Primeira abertura sobre o app Compose:** tema, cor e tela escolhidos lá viram cookies.

## Testar

`script/android_rails_shell_check` roda `RailsShellTest` num emulador contra um Rails isolado; o CI o executa no job
"Android sync cycle on an emulator against real Rails". No mesmo job, `script/android_rails_release_check` usa por fora
o release como o R8 o deixa: ícone, senha, lista, atalho de compras e nova abertura. No celular, `assembleDebug` instala o "Alva Dev" ao lado
do Alva. O servidor precisa ter `POST /api/v1/web_session`.

Só um celular responde: o teclado abre sozinho em Adicionar, a tela fica acesa e marcar vibra em compras, e quanto
tempo leva para abrir.

## Falta

- O aceite da 3.0.0 nos dois celulares e a remoção das telas Compose (etapas 4 e 5 do ADR).
