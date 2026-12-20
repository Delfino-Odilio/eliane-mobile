<p align="center">
  <img src="docs/readme/banner.webp" width="100%" alt="Eliane, OpenCode no seu celular">
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/Dosguinho/eliane-mobile?include_prereleases&style=flat-square&label=release&labelColor=141413&color=4a7dfb" alt="Release mais recente"></a>
  <a href="../../releases"><img src="https://img.shields.io/github/downloads/Dosguinho/eliane-mobile/total?style=flat-square&label=downloads&labelColor=141413&color=3fb98b" alt="Downloads"></a>
  <a href="../../stargazers"><img src="https://img.shields.io/github/stars/Dosguinho/eliane-mobile?style=flat-square&label=stars&labelColor=141413&color=e0a33a" alt="Stars"></a>
  <img src="https://img.shields.io/badge/Android-8%2B-F0EEE6?style=flat-square&labelColor=141413" alt="Android 8+">
  <a href="LICENSE"><img src="https://img.shields.io/github/license/Dosguinho/eliane-mobile?style=flat-square&labelColor=141413&color=F0EEE6" alt="Licença MIT"></a>
</p>

<p align="center">
  <a href="../../releases/latest"><b>Baixar o APK</b></a>
  &nbsp;&nbsp;&nbsp;
  <a href="../../issues/new"><b>Reportar um bug</b></a>
</p>

# Eliane — assistente de voz e OpenCode no Android

A **Eliane** roda um servidor OpenCode completo no seu celular Android. Ela descompacta o Ubuntu 24.04 em proot (sem root), sobe o `opencode serve` no aparelho e entrega um app feito para tela de toque — com **assistente de voz** integrado: você pode colocá-la como assistente padrão do Android e falar com ela pelo gesto/botão do assistente, inclusive com a tela bloqueada.

O agente escreve e executa código, constrói sites que você abre na hora, responde com gráficos e imagens e pode agir no próprio celular. Você não precisa de computador, mas também pode conectar ao OpenCode rodando em um.

Nesta versão (mantida por [@Dosguinho](https://github.com/Dosguinho)):

- **Assistente de voz padrão** — a Eliane pode ser o assistente digital do Android: o gesto/botão abre a tela de voz já ouvindo, você fala, ela manda para o agente e responde por voz.
- **Sem tela de atualização** — nada de janela "nova versão disponível" interrompendo o uso.
- **Build e release pelo GitHub Actions** deste repositório (workflow `instalar.yml`).

<p align="center">
  <img src="docs/readme/home.webp" width="24%" alt="Tela inicial">
  <img src="docs/readme/chat-plot.webp" width="24%" alt="Resposta com gráfico">
  <img src="docs/readme/usage.webp" width="24%" alt="Uso e contexto">
  <img src="docs/readme/providers.webp" width="24%" alt="Provedores">
</p>
<p align="center">
  <img src="docs/readme/settings.webp" width="24%" alt="Configurações">
  <img src="docs/readme/reflect.webp" width="24%" alt="Reflect">
  <img src="docs/readme/devices.webp" width="24%" alt="Dispositivos remotos">
</p>

## Instalação

Baixe o APK na [release mais recente](../../releases/latest) — atualmente a **v0.0.4-beta-2**:

| Aparelho | O que você recebe | Arquivo |
|---|---|---|
| Android 8+, arm64 | O app completo, com servidor OpenCode próprio no celular | `eliane-mobile-v0.0.4-beta-2.apk` |
| Android 32-bit (armv7) | Conecta ao OpenCode de um computador, sem servidor no celular | `eliane-mobile-v0.0.4-beta-2-armv7.apk.zip` |

1. Baixe o APK e instale (o Android vai pedir permissão para instalar de fontes desconhecidas).
2. Se você já tinha uma versão antiga instalada com outra chave de assinatura, **desinstale o app antigo uma vez** antes — a versão nova não instala por cima e os dados locais antigos se perdem.
3. Na primeira abertura, o app baixa o Ubuntu Base e o OpenCode, então precisa de internet e um pouco de espaço livre.
4. Escolha um modelo e comece a conversar — por texto ou por voz.

## Ativar o assistente de voz padrão

1. Abra o app e vá em **Configurações → "Assistente de voz padrão"**.
2. Escolha a **Eliane** como app de assistente digital (ou faça pelo Android: Configurações → Apps → Apps padrão → App de assistente digital → Eliane).
3. Pronto: o gesto/botão do assistente abre a Eliane já ouvindo, ela envia o que você falou para o agente e responde por voz.

## O que ela faz

**Chat completo.** As respostas aparecem digitando, as longas se dividem em cartões por título e os passos do agente se dobram numa linha que você pode abrir. Quando o agente pergunta algo, aparece um cartão com respostas numeradas, resposta livre por texto ou voz, e opção de pular.

**Gráficos e imagens.** Peça um gráfico dos seus números ou um desenho: barras, linhas, pizza, plots matemáticos e imagens SVG são desenhados direto na resposta.

**Artefatos.** Os arquivos que o agente escreve ficam reunidos num lugar só. Páginas e imagens rodam assim que você abre; sites que o agente constrói abrem numa prévia ao vivo que recarrega a cada edição.

**Equipe de agentes.** Ajudantes com nome, papel e modelo próprios trabalham em paralelo como subagentes do OpenCode, e o chat mostra o que cada um está fazendo.

**Revisão do que mudou.** Cada comando, diff e pensamento está a um toque; a saída dos comandos aparece enquanto roda e, no fim da tarefa, você mantém ou desfaz cada arquivo editado.

**Skills e comandos.** Digite `/` para escolher uma skill. Skills são pastas `SKILL.md` comuns — as do Claude ou do ChatGPT importam como estão, e o agente pode escrever novas.

**GitHub.** Entre uma vez com código de dispositivo. O agente pode clonar, commitar, pushar e abrir pull requests como você.

**Ferramentas do celular.** Notificações, lembretes, alarmes, área de transferência, câmera, localização, Downloads e Compartilhar, por um servidor MCP que o app entrega ao agente. Cada ferramenta pode ser desligada.

**Qualquer modelo.** OpenCode Zen e Go, modelos gratuitos, GitHub Copilot, chave de qualquer provedor que o OpenCode suporte, ou seu próprio servidor: Ollama, vLLM, LM Studio ou qualquer coisa que fale a API da OpenAI ou da Anthropic.

**Uso num relance.** Os limites de 5 horas, semanal e mensal, e o que enche a janela de contexto, num anel na barra superior.

**Tarefas longas.** Se o Android parar o servidor no meio de uma tarefa, o chat oferece continuar — ou a tarefa continua sozinha quando o servidor volta.

**Seu computador.** Escaneie um QR code para conectar ao OpenCode do seu computador; chats e memória transitam entre celular e computador na mesma rede.

**Memória.** O agente guarda o que aprende sobre você em arquivos markdown por tema, e você vê e edita tudo.

**Idiomas.** Português brasileiro, inglês e russo.

## Como funciona

- `runtime/` baixa e descompacta o rootfs e o OpenCode e roda tudo via proot (do Termux, embarcado como `libproot.so` em `jniLibs`). O `ServerService` é um serviço em primeiro plano que mantém o servidor vivo.
- `api/` é um cliente REST e SSE para o OpenCode 1.x.
- `data/` guarda estado do chat, catálogo de modelos, uso, memória, skills, login do GitHub, o servidor MCP do celular (`PhoneBridge`), traduções e backup.
- `ui/` é o app em Compose. Os visuais ficam em `ui/theme/Looks.kt`; os blocos de gráfico e imagem, em `ui/components/RichBlocks.kt`.
- `assistant/` traz o assistente de voz: `ElianeVoiceInteractionService`, `AssistantActivity` e `ElianeRecognitionService`.
- `tools/connect-qr.sh` sobe o OpenCode num computador e imprime o QR code para o app.

O OpenCode está fixado na versão 1.19.4 (`RuntimeController.OC_VERSION`), a versão contra a qual o app é testado.

O `targetSdk` é 28 de propósito: a partir do 29, o Android não permite executar binários da pasta de dados do app, e o proot precisa disso (o Termux faz o mesmo). É também por isso que o app é distribuído como APK, e não pela Google Play.

## Build

Localmente (JDK 21 obrigatório):

```
./gradlew :app:assembleDebug
```

Neste repositório, o build de release roda no **GitHub Actions** pelo workflow [`.github/workflows/instalar.yml`](.github/workflows/instalar.yml): ele compila os APKs arm64 e armv7 e publica a release. Para gerar uma nova versão, basta disparar o workflow em **Actions → Instalar eliane-mobile → Run workflow** (branch `main`).

## Contribuindo

Bugs e ideias vão para as [Issues](../../issues). As traduções ficam em `app/src/main/assets/i18n/` como arquivos simples separados por tabulação, um por idioma.

Isto é um beta e tem bugs. Relatos de aparelhos diferentes ajudam muito.

## Licença

O código do app é MIT (veja o arquivo [`LICENSE`](LICENSE)).

A Eliane é um cliente não oficial e não tem afiliação com os desenvolvedores do OpenCode. "OpenCode" é o nome do projeto deles (MIT). O app inclui proot e libtalloc do Termux (GPL-2.0 / LGPL-3.0), cujos fontes estão no projeto Termux, e baixa o Ubuntu Base 24.04 e o OpenCode na primeira abertura; esses mantêm suas próprias licenças. Ícones de provedores vêm de [@lobehub/icons](https://github.com/lobehub/lobe-icons) (MIT); as marcas pertencem aos seus donos. Fontes: Inter, Source Serif 4, Red Hat Display e JetBrains Mono, todas SIL OFL 1.1.

---

## Créditos

Este projeto é baseado no **eliane-mobile** original, criado por **mistqkw** — todos os créditos pela criação do app, da interface e da arquitetura original são dele. Esta versão é uma adaptação mantida por [@Dosguinho](https://github.com/Dosguinho), com assistente de voz padrão, remoção da tela de atualização e build/release próprios.

Copyright (c) 2026 mistqkw — licenciado sob a licença MIT (veja o arquivo [`LICENSE`](LICENSE)).
