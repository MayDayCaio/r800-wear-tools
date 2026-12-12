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

- **Ao abrir o app** com uma sessão pedindo permissão, ele vai direto para o pedido (o que expira primeiro), também se o app já estava aberto em segundo plano; a partir de uma notificação ou do tile ele vai para aquela sessão, e para o pedido dela se houver. Nunca troca de tela depois que você tocou em algo, e uma mensagem que você estava escrevendo fica embaixo do pedido. **Com o app na tela**, um pedido que chega depois também ocupa a tela, assim que ela fica um instante sem toques: ele vai por cima do que você estava fazendo, e ao responder você volta para lá. Nunca tira de você outro pedido que esteja decidindo, nem o teclado enquanto você digita; ele vem depois.
- **Sessões.** Primeiro a que está esperando você. Uma linha fica no centro da tela redonda, com o estado em uma linha própria, o título em até duas (cortado depois de uma palavra inteira) e o projeto; as linhas de cima e de baixo mostram só o título. Cada clique do bisel desce uma linha, com uma vibração curta.
- **Sessão.** Composta para o círculo e centralizada: estado, título, a única ação (ou uma linha dizendo por que não há) e depois a última mensagem. O que rola para cima ou para baixo se estreita com a tela em vez de ser cortado, e a última linha pode subir até o centro. O bisel rola o conteúdo. Uma mensagem para uma sessão que está trabalhando diz «La sesión está ocupada»; se o Mac não consegue iniciar o Claude, «Claude no está disponible en el Mac».
- **Permissão.** A ferramenta, o que ela quer fazer e o tempo restante correndo pela borda. «Denegar» e «Permitir» têm o mesmo tamanho: permitir executa um comando no Mac e não dá para desfazer, então não é mais fácil de acertar. Os dois ignoram toques nos primeiros 0,6 s, para que um toque destinado à tela anterior não responda por você. Negar não pede confirmação. Se o tempo acabar: «Caducó: decide en el Mac». O relógio nunca permite sozinho. O pedido aparece inteiro e rola (com o dedo ou com o bisel). «Permitir» só aparece quando o relógio consegue mostrar tudo: um pedido de `Bash`, `Write`, `Edit`, `MultiEdit` ou `NotebookEdit` que a ponte marca como `complete` (o resumo é o comando ou o caminho inteiro). Nos demais há apenas «Denegar», no mesmo lugar, e a nota «Permitir: en el Mac» onde ficaria o outro botão. Uma resposta que chega depois que a ponte já soltou o pedido diz «Caducó: decide en el Mac».
- **Mensagem**, só para uma sessão parada. Ditado se o relógio tiver reconhecimento de voz, o teclado do sistema se não tiver, e quatro respostas de um toque. Você sempre lê o texto antes de enviar.
- **Estados vazios e de erro.** Dizem o que está acontecendo e o que fazer: «Abre Reloj en el Mac y pulsa Conectar».

## Avisos

Um serviço em primeiro plano mantém uma consulta longa aberta com a ponte e avisa quando uma sessão começa a esperar por você (com «Permitir» e «Denegar» na notificação quando é um pedido de permissão) ou termina um turno. As notificações somem quando a sessão segue adiante. O que já foi avisado fica lembrado mesmo que o serviço reinicie, então volta em silêncio em vez de vibrar de novo. Um botão de uma notificação só responde ao pedido para o qual foi criado: se a sessão já está em outro, o toque não faz nada. Se o Mac não responde, o intervalo entre tentativas cresce: até um minuto com o app aberto e até dez minutos só com o serviço. Abrir o app tenta de novo na hora. Por isso, quando o Mac volta, o primeiro aviso pode demorar até dez minutos.

Vem ligado e tem uma chave em *ajustes*. Gasta um pouco de bateria: o relógio mantém uma conexão aberta. Com a chave desligada nada fica em segundo plano, e o serviço não inicia junto com o relógio.

## Tile

Mostra a sessão mais urgente (estado e título). Um toque abre o app nela.

## Ler o estado a partir de outro app

Um content provider somente leitura permite que outro app do relógio (o launcher) mostre o estado do Claude: o mascote dele consegue distinguir uma sessão pedindo permissão, um Mac fora de alcance e um turno que acabou de terminar.

| | |
|---|---|
| URI | `content://dev.caio.claudewatch.state/urgent` |
| Permissão | `dev.caio.claudewatch.permission.READ_STATE` (nível `normal`: declare com `<uses-permission>`) |
| Linhas | Todas as sessões ativas (sem as `ended`), a mais urgente primeiro na ordem do app (pedidos de permissão abertos, esperando, trabalhando, ociosa, desconhecido), no máximo 8. A primeira linha é a sessão mais urgente. Nenhuma se a ponte não respondeu |
| Colunas | veja abaixo; a projeção é respeitada |
| Extra do cursor `link` | `online` (a ponte respondeu), `unreachable` (há uma ponte configurada mas o Mac não respondeu), `unconfigured` (nunca configurada, ou a chave foi recusada). Não vem enquanto o app ainda não tentou. Leia com `cursor.getExtras()` |

| Coluna | Tipo | Valor |
|---|---|---|
| `title` | texto | O título da sessão em uma linha; `Sesión sin título` quando não tem (nunca o projeto) |
| `status` | texto | O valor da ponte: `waiting`, `working`, `idle`, `unknown` |
| `pending_seconds` | inteiro ou null | Segundos inteiros que restam a um pedido de permissão aberto, de 1 a 86400, calculados a partir da expiração da ponte e do relógio do Mac no momento da consulta; null sem pedido aberto, nunca 0 nem negativo |
| `idle_seconds` | inteiro ou null | Numa linha `idle`, segundos desde que o app viu essa sessão passar de `working` ou `waiting` para `idle` (o `updatedAt` da ponte no primeiro estado ocioso que viu); null quando não viu (por exemplo, o turno terminou sem nada consultando, ou a sessão pode ter feito outro turno entre duas leituras que o app não conseguiu acompanhar) e em qualquer outra linha. Nunca se envia um palpite: o desconhecido é null. O launcher ainda não lê esse valor; uma mudança futura vai mapear `idle_seconds < 180` para o mascote `DONE` |

Sem projeção, as quatro colunas vêm nessa ordem. Com projeção, vêm as colunas conhecidas pedidas, na ordem pedida e uma vez cada, e nomes desconhecidos são ignorados; quando nenhuma conhecida é pedida, vêm as quatro. A seleção e a ordenação são ignoradas. Quem pede só `title` e `status`, ou os lê pelo nome, continua funcionando como antes.

No Android 11 quem lê também precisa de `<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

Uma consulta pode levar alguns segundos porque pode perguntar à ponte, então faça fora da thread principal. O provider notifica a URI sempre que muda o que ele devolveria enquanto o app consulta a ponte, ou seja, com o app na tela ou os avisos ligados: uma sessão que muda de estado, um pedido de permissão novo ou respondido, um turno que termina, o Mac que se perde ou volta. Ao começar a observar chega uma notificação com o estado atual. Mudanças no que não é exposto (o que uma sessão está fazendo, seu projeto, suas mensagens) não notificam. Nada faz polling para isso, e uma contagem regressiva diminuindo não é uma mudança: quem lê desconta `pending_seconds` a partir do momento em que leu.

**Privacidade.** A permissão é `normal` porque o launcher e este app são builds de debug assinados com chaves diferentes, e uma permissão de assinatura não funcionaria. Isso significa que qualquer app instalado no relógio pode pedi-la e ler o provider. Por isso só sai o que o mascote do launcher precisa: as quatro colunas e o extra `link`. Nada de identificadores de sessão, projetos, atividade, mensagens, comandos, caminhos ou tokens, e o título nunca recorre ao nome do projeto.

## Capturas sem relógio

`./gradlew testDebugUnitTest` também desenha todas as telas e estados fora do relógio (Roborazzi sobre os gráficos nativos do Robolectric, com as fontes e os textos reais) na geometria do relógio, 360 × 360 px a 300 dpi, redonda, e grava um PNG por estado em `screenshots/` e folhas de contato de seis em `screenshots/sheets/`. Os PNGs são a tela redonda sobre preto, como uma captura do relógio; nas folhas os cantos fora do círculo são cinza, então o que chega à borda aparece cortado contra ela. Nenhum pixel é verificado: as imagens são para olhar. Os cenários estão em `ScreenshotTest.kt`; adicione um com uma linha `shot("nome") { … }`.

## Código

As decisões ficam em Kotlin puro com testes JUnit: `Model.kt` (leitura do protocolo), `Logic.kt` (ordem, urgência, rótulos, contagem regressiva, o que notificar, ritmo de consulta, o que outros apps podem ler), `Signing.kt` (a assinatura das requisições, com o vetor de teste do protocolo fixado em `SigningTest`), `BridgeClient.kt` (HTTP, testado contra uma ponte falsa em 127.0.0.1) e `ConfigStore.kt`. `Round.kt` tem a geometria da tela redonda (quanto uma linha precisa encolher para não sair da borda) e a página que a usa. `Bridge.kt` cuida do único laço de consulta, compartilhado pela activity, pelo serviço, pelo tile e pelo provider.

## Fontes

Radio Canada (variável, largura e peso) para todas as palavras e números, e Atkinson Hyperlegible Mono só para o que uma ferramenta vai executar no Mac (um comando, um caminho). Ambas sob a SIL Open Font License; as licenças estão em `app/src/main/assets/licenses/`.

O relógio é lido de relance, então nada fica abaixo de 12 sp nem de peso 500; os papéis estão em `Theme.kt` (`Heading`, `Title`, `ProseLines`, `Label`, `Hint`, `Code`). Um bloco de texto ocupa a altura para a qual a tela foi composta, não a que as métricas da fonte dariam, então trocar de fonte não move o layout.
