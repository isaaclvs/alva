<p align="center">
  <img src="public/icon.svg" alt="Marca do Alva" width="96">
</p>

<h1 align="center">Alva</h1>

<p align="center">Lembrou que acabou? Adicione. No mercado, é só marcar.</p>

O Alva é uma lista de compras compartilhada para uso doméstico. Feito para
adicionar produtos com pouca fricção e encontrar tudo com facilidade na hora
das compras, no celular ou no computador.

O projeto é self-hosted e sincroniza alterações em tempo real. No Android há um
app nativo, com widget e atalhos; em qualquer aparelho, o Alva também pode ser
instalado como PWA pelo navegador. O uso atual é de uma única casa, com acesso
restrito pela rede local ou Tailscale. A publicação via Funnel é preparada com
senha compartilhada da casa, lembrada por aparelho por 30 dias.

## Como funciona

- **Adicionar:** tela inicial focada no campo de produtos, posicionado na região
  central do celular para facilitar o alcance. Aceita vários nomes separados
  por vírgula, ponto e vírgula ou quebra de linha, até 30 por envio.
- **Lista:** produtos organizados por categoria e em ordem alfabética, com os
  pendentes antes dos comprados. Busca por parte do nome, sem diferenciar
  maiúsculas ou acentos, e filtro **Só pendentes**.
- **Iniciar compras:** transforma a Lista em um checklist com áreas de toque
  maiores e oculta os controles de edição. Os produtos já
  marcados saem da vista (**Mostrar comprados** os traz de volta) e a busca abre
  pela lupa. Sair desse modo não altera os itens.
- **Categorização que aprende:** um dicionário classifica os produtos
  automaticamente. Corrigir uma categoria pelo lápis ensina o app para as
  próximas adições, sem IA ou serviços externos.
- **Comprar de novo e Habituais:** até cinco sugestões do histórico e um painel
  de produtos escolhidos pela casa para adicionar com poucos toques.
- **Compras:** tela somente leitura, no menu ⋯, com o que cada compra finalizada
  levou, por mês, e o botão **Adicionar tudo de novo** para repetir uma compra
  inteira.
- **Compra feita:** arquiva os produtos marcados e mantém os pendentes na lista.
  Remoções, finalizações e a última marcação oferecem **Desfazer**.
  Ao marcar ou desmarcar, o aviso fica disponível por cerca de cinco segundos
  no aparelho que agiu, inclusive quando o produto marcado some da vista.
- **Compartilhamento ao vivo:** alterações aparecem nos aparelhos conectados
  por Turbo Streams e ActionCable. A lista também pode ser exportada em PDF.
- **Personalização por aparelho:** temas claro e escuro, com destaque teal ou
  rosa, além da preferência de tela e do modo de compras. Uma pessoa pode usar
  rosa claro enquanto outra usa teal escuro na mesma lista.

O Alva mantém o foco em nomes de produtos: não há quantidades, modo offline,
cadastro de contas ou publicação na Play Store. O histórico arquivado alimenta as
sugestões e a tela **Compras**, de onde uma compra inteira volta para a lista com
**Adicionar tudo de novo**.

## Stack

- **Servidor e PWA:** Ruby on Rails, SQLite, Hotwire (Turbo e Stimulus),
  ActionCable e Tailwind CSS. Os testes usam Minitest e Capybara com navegador
  headless.
- **App Android:** Kotlin e Jetpack Compose, em [`android/`](android), como
  cliente online da API v1 do servidor.

## Desenvolvimento local

Use a versão de Ruby indicada em [`.ruby-version`](.ruby-version), Bundler e
SQLite3. O processamento de imagens utiliza libvips; os testes de sistema
precisam de Chrome/Chromium ou navegador compatível.

```bash
bin/setup
```

O comando instala as dependências, prepara o banco e inicia o servidor e o
watcher do Tailwind. Acesse `http://localhost:3000`.

Para preparar o projeto sem iniciar o servidor, ou voltar a executá-lo depois:

```bash
bin/setup --skip-server
bin/dev
```

Comandos úteis:

```bash
bin/rails db:seed          # categorias e dicionário; preserva entradas aprendidas
bin/rails dictionary:recategorize  # move itens em "Outros" que o dicionário agora conhece
bin/rails test             # testes de unidade e integração
bin/rails test:system      # testes de sistema (rodar após a suíte anterior)
bin/rubocop               # estilo Ruby
```

Se necessário, indique o binário do navegador nos testes de sistema:

```bash
CHROME_BIN=/caminho/do/navegador bin/rails test:system
```

## Acesso no celular e instalação

Para testar na rede local, compile o CSS e disponibilize o servidor nas
interfaces de rede:

```bash
bin/rails tailwindcss:build
bin/rails server -b 0.0.0.0
```

No celular conectado ao mesmo Wi-Fi, abra `http://<ip-do-servidor>:3000`.
Para acesso fora de casa, conecte o servidor e os celulares à rede Tailscale e
utilize o endereço do servidor nessa rede. O servidor deve permanecer ligado
e conectado.

Para instalar como PWA, use o endereço HTTPS do servidor e a opção **Instalar
app** ou **Adicionar à tela inicial** do navegador. O service worker requer
um contexto seguro (HTTPS ou localhost); acessar por IP via HTTP permite usar
a lista, mas não garante a instalação como PWA. Tailscale Serve é uma opção
para disponibilizar HTTPS dentro da rede Tailscale.

O service worker não fornece cache offline: o app precisa de conexão para
funcionar. Para disponibilizar sem VPN, configure primeiro a proteção por senha e HTTPS,
conforme o [guia de implantação via Funnel](docs/deployment/tailscale-funnel.md).
Instalações sem senha devem permanecer restritas à rede de confiança.

## APK Android

O app está na versão 3.0.0 e precisa do Android 9 ou superior. Instale o
[APK do Alva](https://atlas.taild80ca0.ts.net/downloads/Alva-3.0.0.apk)
diretamente no Android, sem Play Store. Ao abrir o arquivo, o Android pode pedir
permissão para instalar aplicativos dessa origem. O app usa a mesma lista da PWA
e pede a senha da casa uma vez; o Atlas deve continuar ligado e o celular
conectado à internet.

Quem tem uma versão 2.x ou 1.x pode instalar por cima, sem
desinstalar. Consulte o [guia do APK](docs/deployment/android-apk.md) para
informações sobre build, assinatura e atualizações.

## Hospedagem e dados

O projeto inclui [Dockerfile](Dockerfile) e uma configuração de referência
para [Kamal](config/deploy.yml). Ajuste os exemplos ao seu ambiente antes de
utilizá-los; eles não representam necessariamente a instalação em uso.

Em produção, preserve o diretório `storage/`, que contém os bancos SQLite,
entre atualizações e configure seu backup. O CI verifica testes, estilo,
análises de segurança, migrações, seeds e inicialização em produção.

## Documentação

- [Contexto do projeto e convenções](AGENTS.md)
- [Marca e arquivos dos ícones](docs/brand/README.md)
- [Paleta rosa clara e contrastes](docs/brand/pink-light.md)
- [Plano do modo de compras](docs/plans/shopping-mode.md)

O trabalho é acompanhado nas [issues do GitHub](https://github.com/isaaclvs/alva/issues).
O [Linear, time ALV](https://linear.app/alva-isaac/team/ALV/all) guarda o histórico
do MVP e da PWA.
