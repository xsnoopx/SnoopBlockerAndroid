# Snoop Blocker 1.0.13

- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.13` (versionCode `21`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- APK assinado, tamanho e SHA-256: preencher somente depois de gerar e conferir o APK final.

Página do app: <https://snoop-apps.pages.dev/#apps>

## Anúncios que escapavam em apps

Relato: em um aplicativo de arquivos, os anúncios continuavam com o Snoop Blocker, mas sumiam com um DNS privado com filtragem.

- **DNS reforçado, ligado por padrão:** a lista local bloqueia primeiro, no aparelho; as consultas liberadas vão a um resolvedor público de filtragem (`94.140.14.14`/`94.140.15.15` e IPv6 equivalentes quando houver IPv6 global), com fallback para o DNS da rede e reservas públicas. O interruptor fica em **MOSTRAR + OPÇÕES > DIAGNÓSTICO**; desligado, usa só o DNS da rede/reservas. No modo reforçado, as consultas liberadas são enviadas a esse resolvedor.
- **DNS por IPv6:** endereço/DNS virtual IPv6 com rota só para o servidor virtual `/128`, sem capturar o restante do tráfego IPv6/464XLAT. Se o aparelho recusar, volta ao modo IPv4 anterior.
- **CNAME cloaking:** resposta cujo CNAME/DNAME aponte para domínio bloqueado localmente é substituída por NXDOMAIN, respeitando exceções.
- **Lista suplementar:** hosts móveis de anúncios que faltavam e endpoints DoH públicos conhecidos, sem bloquear domínios amplos de serviços inteiros. Total: **206.534 domínios**.
- Continua fora do alcance: DoH com IP fixo dentro do app e anúncio servido pelo mesmo domínio do conteúdo.

## Testado

- Testes estáticos locais da lista suplementar, do parser de CNAME e dos pacotes IPv6 .
- Pendente antes de publicar: compilar o APK assinado, instalar no aparelho e confirmar o aplicativo de arquivos sem anúncios, a navegação normal em Wi-Fi/dados móveis e o interruptor do DNS reforçado.
