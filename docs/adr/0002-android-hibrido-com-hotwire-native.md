---
status: accepted
---

# Android híbrido: telas do Rails, widgets em Kotlin

Em 01/01/2027, o usuário decidiu trocar as telas Compose do app Android pelas
páginas do Rails, abertas numa casca Hotwire Native. Widgets, painel rápido,
pareamento e cofre da credencial continuam em Kotlin.

Motivo: as telas nativas foram escolhidas para funcionar offline
([ADR 0001](0001-android-offline-com-rails.md)). Com o offline pausado, elas
ficaram sendo uma cópia da PWA, e cada mudança de interface é feita, testada e
revisada duas vezes. React Native, Flutter e Capacitor também manteriam uma
segunda interface ou exigiriam reescrever os widgets. Só a PWA eliminaria o APK,
mas perderia os widgets e o painel rápido.

## Consequências

- **Telas novas e ajustes de interface são feitos só na web.** As telas Compose
  recebem apenas correções do que impede o uso, até serem removidas.
- Continuam iguais o `applicationId`, a chave de assinatura, o `versionCode`
  crescente e os nomes dos componentes de widget e de `QuickAddActivity`: o APK
  novo instala por cima do atual e os widgets na tela inicial seguem funcionando.
- A credencial `sync` no Keystore abre a sessão web por
  `POST /api/v1/web_session`, sem pedir a senha de novo. O segredo nunca chega ao
  JavaScript.
- A página precisa funcionar sem as pontes nativas: ela é a mesma da PWA.
- `minSdk` sobe de 24 para 28, exigência do Hotwire Native.
- O app continua sem funcionar offline. Se escrever sem rede voltar a ser um
  objetivo, esta decisão precisa ser revista antes de retomar a #33.
- O código offline pausado permanece no repositório até o usuário decidir o
  contrário.

## Etapas

1. Sessão web pela credencial.
2. Casca na variante debug, sem alterar o release. Primeiro o que ainda não foi
   verificado num aparelho: teclado em Adicionar, tempo de abertura, tela acesa e
   vibração em compras.
3. O que sobrar de integração. Sair, PDF, atalhos e widgets já ficaram na etapa 2, sem pontes JavaScript.
4. Versão 3.0.0 nos dois celulares, com uso real e aceite do usuário.
5. Remoção das telas Compose, dos seus testes e dos restos do TWA.

A 3.0.0 está publicada e aguarda o aceite. Se for preciso voltar às telas Compose, uma
correção da 2.0.9 parte do commit `4d476f1`, com `versionCode` maior que o da 3.0.0.
