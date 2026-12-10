# Snoop Blocker 1.0.13

- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.13` (versionCode `21`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- APK assinado, tamanho e SHA-256: preencher somente depois de gerar e conferir o APK final.

Página do app: <https://snoop-apps.pages.dev/#apps>

## Anúncios que escapavam em apps

Relato: no File Manager (`com.alphainventor.filemanager`) os anúncios continuavam com o Snoop Blocker, mas sumiam com o DNS privado `dns.adguard-dns.com`.

- **DNS reforçado (AdGuard), ligado por padrão:** a lista local bloqueia primeiro, no aparelho; as consultas liberadas vão ao AdGuard DNS público (`94.140.14.14`/`94.140.15.15` e IPv6 equivalentes quando houver IPv6 global), com fallback para o DNS da rede e reservas públicas. O interruptor fica em **MOSTRAR + OPÇÕES > DIAGNÓSTICO**; desligado, usa só o DNS da rede/reservas. No modo reforçado, as consultas liberadas são enviadas ao AdGuard.
- **DNS por IPv6:** endereço/DNS virtual IPv6 com rota só para o servidor virtual `/128`, sem capturar o restante do tráfego IPv6/464XLAT. Se o aparelho recusar, volta ao modo IPv4 anterior.
- **CNAME cloaking:** resposta cujo CNAME/DNAME aponte para domínio bloqueado localmente é substituída por NXDOMAIN, respeitando exceções.
- **Lista suplementar:** hosts móveis/Google que faltavam e endpoints DoH públicos conhecidos, sem bloquear `google.com`/`googleapis.com` inteiros. Total: **206.534 domínios**.
- Continua fora do alcance: DoH com IP fixo dentro do app e anúncio servido pelo mesmo domínio do conteúdo.

## Testado

- Testes estáticos locais da lista suplementar, do parser de CNAME e dos pacotes IPv6 (sem Android SDK nesta máquina).
- Pendente antes de publicar: compilar o APK assinado, instalar no aparelho e confirmar o File Manager sem anúncios, a navegação normal em Wi-Fi/dados móveis e o interruptor do DNS reforçado.
