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

## Script de inicialização

[`watch-helper/android-helper.sh`](watch-helper/android-helper.sh) substitui `/oem/r800dev/android-helper.sh` no relógio. [`android-helper.patch`](watch-helper/android-helper.patch) mostra as mudanças em relação ao original:

- não cai no modo Wi-Fi do helper sem a configuração dele, o que deixava o Wi-Fi morto após uma inicialização lenta
- reinicia o Wi-Fi a cada 4 minutos enquanto estiver fora
- o bloqueio de root é aplicado antes de o telnet começar a escutar, então o shell nunca fica acessível pela rede durante a inicialização
- as respostas para outros dispositivos do Tailscale voltam pelo túnel (`ip rule … pref 9990`)

O script original faz parte do port da Depth118 (MIT).
