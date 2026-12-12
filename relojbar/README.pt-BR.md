[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# Reloj

App da barra de menus do macOS para encontrar, conectar e gerenciar o relógio Wear OS com root por ADB (TCP 5555).

## Compilar

```sh
swift test         # parsers, comandos root, a ponte do Claude Code e seu servidor HTTP
./build-app.sh     # gera build/Reloj.app (assinatura ad hoc, só barra de menus)
```

Requer macOS 14 ou superior, Swift 6 e `adb` (platform-tools do SDK do Android; encontrado automaticamente). Opcional: Tailscale (encontra o relógio em qualquer rede) e `scrcpy` (espelhar a tela). Copie `build/Reloj.app` para `/Applications` para o Spotlight e o Raycast o encontrarem.

## Uso

Um ícone de relógio aparece na barra de menus. Permita o acesso à rede local e as notificações quando o macOS pedir.

- **Conectar**: tenta o último IP, os dispositivos ADB conectados, mDNS, os dispositivos Android online no Tailscale e, por fim, varre a porta 5555 nas redes /24 do Mac. Confirma o modelo `Google Pixel Watch` e, se aparecer "No route to host", reinicia o servidor adb.
- **Estado**: IP, bateria, armazenamento livre, bloqueio de root pela rede e suas exceções. Uma verificação em segundo plano a cada minuto avisa quando o relógio conecta ou desconecta.
- **Ações**: ver a tela (scrcpy), shell root no Terminal, captura na Mesa, instalar um APK, bloquear ou abrir o root pela rede, liberar o IP do Tailscale deste Mac mesmo bloqueado e reiniciar.
- **Abrir al iniciar sesión**: abre o app ao iniciar a sessão (ativado por padrão na primeira vez, para os avisos continuarem após reiniciar o Mac).

## Claude Code

O Reloj também roda um pequeno servidor HTTP, a ponte, para o relógio acompanhar suas sessões do Claude Code: ver o que cada uma está fazendo, permitir ou negar uma permissão e enviar uma mensagem. O contrato está em [`docs/claude-bridge-protocol.md`](../docs/claude-bridge-protocol.md).

- **Ponte**: inicia com o app na porta 47800. Os hooks só são aceitos a partir deste Mac. O relógio assina cada requisição (HMAC-SHA256 com a hora e um número de uso único) com uma chave compartilhada que nunca trafega pela rede. A chave é criada na primeira execução em `~/Library/Application Support/Reloj/bridge.json` (modo 0600).
- **Hooks de Claude Code**: a chave adiciona oito hooks `http` ao `~/.claude/settings.json`, ou remove exatamente esses. Nada é gravado até você acioná-la. Antes, uma cópia do arquivo com data é salva ao lado, e o resto das suas configurações fica como estava. As sessões novas carregam os hooks. Se o arquivo estiver quebrado, uma nota laranja embaixo da chave avisa assim que você abre o menu, com a linha para olhar e um botão que abre o arquivo; o Reloj nunca o corrige por você, e a chave fica desativada até ele estar certo.
- **Sessões**: título, projeto e estado de cada sessão aberta. Uma permissão pendente mostra o que foi pedido, com **Permitir** e **Denegar**. **Permitir** só aparece quando o comando ou o caminho do arquivo cabe inteiro na linha, aqui e no relógio; caso contrário, você pode negar ou revisar no Claude Code. Chega uma notificação quando uma sessão fica esperando ou termina um turno.
- **Permissões**: um pedido espera o relógio por até 60 s, e só se o app do relógio ou seus avisos estiveram atentos à ponte nos últimos 90 s. Caso contrário, ou quando o tempo acaba, quem decide é o diálogo do próprio Claude Code. A ponte nunca permite por conta própria.
- **Relógio**: depois de conectar, o Reloj grava os endereços deste Mac (Tailscale primeiro, depois a rede local) e a chave em `/data/misc/reloj/bridge.json` no relógio pelo shell root, e de novo quando mudam. A chave é passada ao `adb` pela entrada padrão, nunca como argumento, então não aparece no `ps`.
- **Mensagens**: uma mensagem vinda do relógio executa `claude -p --resume <id> -- <texto>` na pasta da sessão, só enquanto a sessão está em repouso.

`RELOJ_E2E=1 swift test --filter ClaudeEndToEnd` passa um `claude -p` real pela ponte em uma porta livre, com hooks de projeto em uma pasta temporária. Usa a sua conta do Claude Code.

A interface está em espanhol.
