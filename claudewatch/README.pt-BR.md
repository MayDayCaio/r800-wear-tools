[English](README.md) · [Español](README.es.md) · **Português (Brasil)**

# Claude para o relógio

Um app de Wear OS que funciona como controle remoto das sessões do Claude Code que rodam no seu Mac: você vê o que cada uma está fazendo, permite ou nega um pedido de permissão e manda uma mensagem para uma sessão que está parada. A interface está em espanhol.

Ele conversa com a ponte que fica dentro do app de barra de menus Reloj. O contrato entre os dois está em [`docs/claude-bridge-protocol.md`](../docs/claude-bridge-protocol.md).

Feito para um Samsung Galaxy Watch SM-R800 com um port não oficial do Wear OS 3.5 (Android 11, tela redonda de 360×360, bisel giratório).

## Compilar e testar

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```

Precisa de JDK 17 e do SDK do Android (`local.properties` com `sdk.dir`). O APK fica em `app/build/outputs/apk/debug/app-debug.apk`. A versão release sai assinada se existir `../private/signing/release.properties`.

## Conexão

Não se digita nada no relógio. O Reloj grava `/data/misc/reloj/bridge.json` (hosts, porta, token) pelo shell de root. O app lê esse arquivo uma vez pelo telnet local de root (`127.0.0.1:23`), guarda uma cópia no armazenamento privado e lê de novo quando a ponte recusa suas requisições ou não responde. Os hosts são tentados em ordem. Se o arquivo traz um endereço do Tailscale (`100.64.0.0/10`), o app usa só esse; os da rede local só são usados quando não há nenhum endereço do Tailscale.

A ponte fala HTTP sem criptografia e o token nunca trafega: ele é a chave de uma assinatura HMAC-SHA256 que cada requisição leva, junto com a hora e um nonce que a ponte aceita uma única vez (protocolo, «Version 2»). Uma requisição copiada não pode ser repetida nem alterada. Se o relógio está com a hora errada, a primeira recusa da ponte informa a hora dela e o app tenta de novo uma vez. Assinar não é criptografar: pelo Tailscale o enlace é criptografado; numa rede local dá para ler o que o relógio mostra e envia, então sem Tailscale use só numa rede de confiança.

## Telas

- **Sessões.** Primeiro a que está esperando você. Uma linha fica no centro da tela redonda; cada clique do bisel desce uma linha, com uma vibração curta.
- **Sessão.** Estado, título, a ação e depois a última mensagem. O bisel rola o conteúdo. Uma mensagem para uma sessão que está trabalhando diz «La sesión está ocupada»; se o Mac não consegue iniciar o Claude, «Claude no está disponible en el Mac».
- **Permissão.** A ferramenta, o que ela quer fazer e o tempo restante correndo pela borda. «Denegar» e «Permitir» têm o mesmo tamanho: permitir executa um comando no Mac e não dá para desfazer, então não é mais fácil de acertar. Os dois ignoram toques nos primeiros 0,6 s, para que um toque destinado à tela anterior não responda por você. Negar não pede confirmação. Se o tempo acabar: «Caducó: decide en el Mac». O relógio nunca permite sozinho. O pedido aparece inteiro e rola (com o dedo ou com o bisel). «Permitir» só aparece quando o relógio consegue mostrar tudo: um pedido de `Bash`, `Write`, `Edit`, `MultiEdit` ou `NotebookEdit` que a ponte marca como `complete` (o resumo é o comando ou o caminho inteiro). Nos demais há apenas «Denegar», no mesmo lugar, e a nota «Permitir: en el Mac» onde ficaria o outro botão. Uma resposta que chega depois que a ponte já soltou o pedido diz «Caducó: decide en el Mac».
- **Mensagem**, só para uma sessão parada. Ditado se o relógio tiver reconhecimento de voz, o teclado do sistema se não tiver, e quatro respostas de um toque. Você sempre lê o texto antes de enviar.
- **Estados vazios e de erro.** Dizem o que está acontecendo e o que fazer: «Abre Reloj en el Mac y pulsa Conectar».

## Avisos

Um serviço em primeiro plano mantém uma consulta longa aberta com a ponte e avisa quando uma sessão começa a esperar por você (com «Permitir» e «Denegar» na notificação quando é um pedido de permissão) ou termina um turno. As notificações somem quando a sessão segue adiante. O que já foi avisado fica lembrado mesmo que o serviço reinicie, então volta em silêncio em vez de vibrar de novo. Um botão de uma notificação só responde ao pedido para o qual foi criado: se a sessão já está em outro, o toque não faz nada. Se o Mac não responde, o intervalo entre tentativas cresce: até um minuto com o app aberto e até dez minutos só com o serviço. Abrir o app tenta de novo na hora. Por isso, quando o Mac volta, o primeiro aviso pode demorar até dez minutos.

Vem ligado e tem uma chave em *ajustes*. Gasta um pouco de bateria: o relógio mantém uma conexão aberta. Com a chave desligada nada fica em segundo plano, e o serviço não inicia junto com o relógio.

## Tile

Mostra a sessão mais urgente (estado e título). Um toque abre o app nela.

## Ler o estado a partir de outro app

Um content provider somente leitura permite que outro app do relógio (o launcher) mostre o estado do Claude.

| | |
|---|---|
| URI | `content://dev.caio.claudewatch.state/urgent` |
| Permissão | `dev.caio.claudewatch.permission.READ_STATE` (nível `normal`: declare com `<uses-permission>`) |
| Colunas | `title` (texto), `status` (texto: `waiting`, `working`, `idle`, `unknown`) |
| Linhas | Uma, a da sessão mais urgente. Nenhuma se não há sessão ativa, a ponte não está configurada ou o Mac não responde |

No Android 11 quem lê também precisa de `<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

Só esses dois valores saem do app: nada de identificadores, mensagens, projetos ou tokens. A projeção, a seleção e a ordenação são ignoradas. Uma consulta pode levar alguns segundos porque pode perguntar à ponte, então faça fora da thread principal. O provider notifica a URI quando o resumo muda e os avisos estão ligados.

A permissão é `normal` porque o launcher e este app são builds de debug assinados com chaves diferentes, e uma permissão de assinatura não funcionaria. Qualquer app instalado no relógio pode pedi-la.

## Código

As decisões ficam em Kotlin puro com testes JUnit: `Model.kt` (leitura do protocolo), `Logic.kt` (ordem, urgência, rótulos, contagem regressiva, o que notificar, ritmo de consulta), `Signing.kt` (a assinatura das requisições, com o vetor de teste do protocolo fixado em `SigningTest`), `BridgeClient.kt` (HTTP, testado contra uma ponte falsa em 127.0.0.1) e `ConfigStore.kt`. `Bridge.kt` cuida do único laço de consulta, compartilhado pela activity, pelo serviço, pelo tile e pelo provider.

## Fontes

Cormorant e JetBrains Mono, ambas sob a SIL Open Font License. As licenças estão em `app/src/main/assets/licenses/`.
