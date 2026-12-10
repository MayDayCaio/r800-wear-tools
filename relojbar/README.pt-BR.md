[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# Reloj

App da barra de menus do macOS para encontrar, conectar e gerenciar o relógio Wear OS com root por ADB (TCP 5555).

## Compilar

```sh
swift test         # testes de parsers e de comandos root
./build-app.sh     # gera build/Reloj.app (assinatura ad hoc, só barra de menus)
```

Requer macOS 14 ou superior, Swift 6 e `adb` (platform-tools do SDK do Android; encontrado automaticamente). Opcional: Tailscale (encontra o relógio em qualquer rede) e `scrcpy` (espelhar a tela). Copie `build/Reloj.app` para `/Applications` para o Spotlight e o Raycast o encontrarem.

## Uso

Um ícone de relógio aparece na barra de menus. Permita o acesso à rede local e as notificações quando o macOS pedir.

- **Conectar**: tenta o último IP, os dispositivos ADB conectados, mDNS, os dispositivos Android online no Tailscale e, por fim, varre a porta 5555 nas redes /24 do Mac. Confirma o modelo `Google Pixel Watch` e, se aparecer "No route to host", reinicia o servidor adb.
- **Estado**: IP, bateria, armazenamento livre, bloqueio de root pela rede e suas exceções. Uma verificação em segundo plano a cada minuto avisa quando o relógio conecta ou desconecta.
- **Ações**: ver a tela (scrcpy), shell root no Terminal, captura na Mesa, instalar um APK, bloquear ou abrir o root pela rede, liberar o IP do Tailscale deste Mac mesmo bloqueado e reiniciar.
- **Abrir al iniciar sesión**: abre o app ao iniciar a sessão (ativado por padrão na primeira vez, para os avisos continuarem após reiniciar o Mac).

A interface está em espanhol.
