[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# r800-wear-tools

[![CI](https://github.com/MayDayCaio/r800-wear-tools/actions/workflows/ci.yml/badge.svg)](https://github.com/MayDayCaio/r800-wear-tools/actions/workflows/ci.yml)

Ferramentas para um Samsung Galaxy Watch de 2018 (SM-R800) com o [port não oficial do Wear OS 3.5 da Depth118](https://github.com/Depth118/galaxy-watch-wearos), com root pelo shell telnet do modo desenvolvedor.

| Pasta | O que é |
|---|---|
| [`rootctl/`](rootctl) | **Root**, app e bloco do Wear OS: mostra o estado do shell root e bloqueia o acesso root pela rede |
| [`relojbar/`](relojbar) | **Reloj**, app da barra de menus do macOS: encontra o relógio (rede local ou Tailscale), mostra o estado, espelha a tela e gerencia o bloqueio |
| [`watchface/`](watchface) | **Carta celeste**, mostrador com um mapa do céu real e um anel de luz de 24 horas |
| [`launcher/`](launcher) | Um lançador de apps mínimo |
| [`watch-helper/`](watch-helper) | Script de inicialização do modo desenvolvedor com patch (recuperação do Wi-Fi, rotas do Tailscale) |
| [`mockups/`](mockups) | Protótipos HTML dos mostradores |

## Segurança

O telnet do modo desenvolvedor na porta 23 é um shell root **sem senha**. O bloqueio (nos dois apps) descarta a porta 23 em todas as interfaces exceto loopback, incluindo Wi-Fi e Tailscale. Endereços IPv4 confiáveis podem passar. O `adb shell` continua funcionando porque chega ao telnet pelo loopback, e o ADB exige uma chave autorizada.

O estado do bloqueio fica no relógio, em `/data/misc/reloj/` (só root). Assim os dois apps o compartilham e o relógio o reaplica ao iniciar:

- `locked`: `1` ou `0`
- `trusted`: um endereço IPv4 por linha

Se você usa Tailscale, também pode limitar quem chega ao relógio na [política de acesso](https://login.tailscale.com/admin/acls). Por exemplo, marque seus servidores com `tag:server` e deixe só os seus dispositivos chegarem a tudo:

```json
{
  "tagOwners": { "tag:server": ["autogroup:admin"] },
  "acls": [
    { "action": "accept", "src": ["autogroup:member"], "dst": ["*:*"] },
    { "action": "accept", "src": ["tag:server"], "dst": ["tag:server:*"] }
  ]
}
```

Confira na pré-visualização do editor antes de salvar: os servidores marcados perdem o acesso aos seus dispositivos pessoais.

## Baixar

Os APKs assinados (Root, Carta celeste) e o `Reloj.app` estão em [Releases](https://github.com/MayDayCaio/r800-wear-tools/releases). O `Reloj.app` tem assinatura ad hoc: na primeira vez, clique com o botão direito e escolha Abrir. Os APKs de release usam outra chave que as builds de debug locais, então desinstale antes a de debug.

## Compilar

- Apps do relógio: Android SDK 36 e JDK 17. Rode `./gradlew testDebugUnitTest assembleDebug` em `rootctl/`, `watchface/` ou `launcher/`. Instale com `adb install -r app/build/outputs/apk/debug/app-debug.apk`. As builds de release só são assinadas se existir `private/signing/release.properties` (fora do repo).
- App do Mac: veja [`relojbar/README.pt-BR.md`](relojbar/README.pt-BR.md).

## Pacotes de mascote próprios

Os dois estilos do launcher com mascote (Terminal e Compañero) desenham o Tic, o robô do próprio launcher. Você pode colocar sua própria arte no lugar dele, para uso pessoal, copiando um pacote para o relógio. O repositório não inclui nenhuma arte além do Tic.

Uma pasta por pacote, na pasta do app no relógio:

```
/sdcard/Android/data/dev.caio.watchlauncher/files/mascots/
  mypack/
    pack.json        (opcional)
    idle.png         (ou idle.gif)
    sleeping.png
    typing.gif
    waving.png
    asking.png
    celebrating.png
    unplugged.png
```

- Uma imagem por pose: `sleeping`, `idle`, `typing`, `waving`, `asking`, `celebrating`, `unplugged`, cada uma `.gif` (animada) ou `.png` (uma faixa horizontal de quadros quadrados: número de quadros = largura / altura). Se uma pose tiver os dois, o `.gif` é usado. Uma pose ausente usa `idle`; sem `idle`, as poses ausentes mostram o Tic e o pacote aparece como incompleto.
- O launcher escolhe a pose pelo estado do Claude, como faz com o Tic:

  | Estado do Claude | Arquivo |
  | --- | --- |
  | sem sessão | `sleeping` |
  | ocioso | `idle` (`sleeping` à noite) |
  | trabalhando | `typing` |
  | esperando você | `waving` |
  | pedindo permissão | `asking` |
  | concluído | `celebrating` (`sleeping` à noite) |
  | sem conexão | `unplugged` |

- `pack.json` é opcional: `name` (o nome no seletor, até 40 caracteres), `fps` (de 1 a 12, só faixas PNG; os GIFs mantêm seus próprios tempos), `scale` (`"integer"`, o padrão: escala de pixels em números inteiros; `"fit"`: preencher o espaço). Exemplo:

  ```json
  {"name": "Meu mascote", "fps": 6, "scale": "integer"}
  ```

- Limites: 2 MB e 64 quadros por arquivo, tela do GIF de até 1024 x 1024. As imagens são escaladas sem suavização (pixel art continua nítida) e reduzidas se forem maiores que o espaço do mascote. Na tela sempre ativa, o primeiro quadro é desenhado escurecido, parado e com metade do tamanho.
- Pedir permissão deve parecer urgente: o Tic levanta um ponto de exclamação, e o launcher desenha o mesmo sinal sobre a borda esquerda da sua imagem `asking`, então deixe um pouco de espaço ali.
- Um arquivo com defeito nunca derruba o launcher: aquela pose mostra o Tic e o motivo é registrado uma vez (`adb logcat -s MascotPacks`).

Abra o launcher uma vez depois de instalá-lo, para que o sistema crie a pasta dele, e copie o pacote:

```sh
adb push ./mypack /data/local/tmp/
adb shell "mkdir -p /sdcard/Android/data/dev.caio.watchlauncher/files/mascots/mypack && cp /data/local/tmp/mypack/* /sdcard/Android/data/dev.caio.watchlauncher/files/mascots/mypack/ && rm -r /data/local/tmp/mypack"
```

Um `adb push` direto para essa pasta falha no Android 11 (`remote fchown failed`), então o pacote passa por `/data/local/tmp` e é copiado com `cp`.

Toque e segure a tela inicial para abrir o seletor de estilos; a página depois dos estilos é **Mascota**: toque nela para passar do Tic a cada pacote encontrado. Os pacotes são lidos de novo sempre que o seletor abre e sempre que a tela inicial volta.

Você é responsável por ter o direito de usar as imagens que carrega.

## Script de inicialização

[`watch-helper/android-helper.sh`](watch-helper/android-helper.sh) substitui `/oem/r800dev/android-helper.sh` no relógio. [`android-helper.patch`](watch-helper/android-helper.patch) mostra as mudanças em relação ao original:

- não cai no modo Wi-Fi do helper sem a configuração dele, o que deixava o Wi-Fi morto após uma inicialização lenta
- reinicia o Wi-Fi a cada 4 minutos enquanto estiver fora
- o bloqueio de root é aplicado antes de o telnet começar a escutar, então o shell nunca fica acessível pela rede durante a inicialização
- as respostas para outros dispositivos do Tailscale voltam pelo túnel (`ip rule … pref 9990`)

O script original faz parte do port da Depth118 (MIT).
