# Snoop Blocker — Android

> Bloqueio de anúncios e rastreadores por VPN local (DNS), sem root.

## Release 1.0.13 (em preparação)

- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.13` (versionCode `21`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- APK assinado, tamanho e SHA-256: preencher somente depois de gerar e conferir o APK final.

Página do app: <https://snoop-apps.pages.dev/#apps>

## Novidades da 1.0.13

Relato: no File Manager (`com.alphainventor.filemanager`) os anúncios continuavam aparecendo com o Snoop Blocker, mas sumiam usando o DNS privado `dns.adguard-dns.com`. A lista local já cobria os domínios principais do AdMob, então a correção fecha as brechas ao redor dela:

- **DNS reforçado (AdGuard), ligado por padrão:** a lista local continua bloqueando primeiro, no aparelho. As consultas que ela libera são enviadas ao AdGuard DNS público (`94.140.14.14`/`94.140.15.15` e IPv6 equivalentes quando a rede tem IPv6 global), que filtra o que a lista estática não conhece. Se o AdGuard falhar, o app cai para o DNS da rede e depois para as reservas públicas. O interruptor fica em **MOSTRAR + OPÇÕES > DIAGNÓSTICO**; desligado, volta ao comportamento anterior (só DNS da rede/reservas). Nenhuma consulta vai para servidor do autor, mas no modo reforçado as consultas liberadas vão ao AdGuard — isso está dito na tela.
- **DNS também por IPv6:** a VPN ganha endereço/DNS virtual IPv6 (`fd10:111:222::2`/`fd10:111:222::1`) com rota só para o servidor virtual `/128`. Não há rota padrão IPv6: o restante do tráfego IPv6, inclusive redes móveis IPv6/464XLAT, segue pela rede de baixo. Se o aparelho recusar o IPv6, o app volta ao desenho IPv4 + `allowFamily(AF_INET6)`.
- **CNAME cloaking:** se a resposta do upstream apontar (CNAME/DNAME) para um domínio da lista local ou dos bloqueios personalizados, ela é substituída por NXDOMAIN. Exceções são respeitadas tanto no nome consultado quanto no alvo.
- **Lista suplementar:** `snoop-dns-extra.txt` adiciona hosts móveis/Google que faltavam (ex.: `ads.google.com`, `pagead.l.google.com`, `adservices.google.com`) e endpoints DoH públicos conhecidos, sem bloquear `google.com`/`googleapis.com` inteiros. Total: **206.534 domínios**.
- Limite que continua: DoH com IP fixo dentro do app, anúncio servido pelo mesmo domínio do conteúdo e DNS privado do Android configurado com nome ainda podem passar por fora de um bloqueio por DNS.

## Release 1.0.12

- APK assinado: `dist/SnoopBlocker-1.0.12.apk`
- Tamanho: `1.569.240` bytes (aprox. 1,50 MB)
- SHA-256: `33B19818531A92A492332CACFDCA88FE0E5D89D90323491C9D77C0A76B792197`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.12` (versionCode `20`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.12>

## Novidades da 1.0.12

### O bloqueio parava de valer e o aparelho esquentava

Relato: ao liberar alguns apps da VPN, o bloqueio parava de funcionar; só voltava ao desligar e religar a proteção. O celular também esquentava.

A lista de apps reinicia a sessão da VPN por dentro. Era nesse reinício que apareciam dois defeitos:

1. **A consulta de DNS era abortada por EPERM.** O encaminhamento fazia `protect(socket)` e, em seguida, `Network.bindSocket(socket)` na rede escolhida. Em parte dos aparelhos esse bind falha com `EPERM` quando já existe VPN ativa, e o código tratava a falha como "servidor mudo": a consulta morria ali, sem nem sair para a rede. Resultado: os domínios da lista continuavam bloqueados, mas **todo o resto deixava de resolver**. Página que não abre, app que fica tentando de novo (e esquentando) e navegador que cai no próprio resolvedor — exatamente a sensação de "o bloqueio parou de funcionar". Agora o socket só é protegido, que é o suficiente: ele sai pela rede padrão do aparelho, como o resolvedor do sistema. Nenhuma consulta depende mais do bind.
2. **O leitor antigo fechava o túnel novo.** Cada sessão gravava em campos mutáveis (`input`/`output`/`tun`) que a thread de leitura relia a cada pacote. A thread antiga ficava presa no `read()` até o `closeTun()`; quando o restart era rápido, ela acordava depois, caía no `finally` e executava a limpeza **da sessão nova**: fechava o túnel recém-criado e chamava `stopForeground`/`stopSelf`. A tela continuava "Protegido" e o `tun0` continuava de pé, mas nada passava pelo bloqueador até reiniciar tudo. Agora cada estabelecimento cria uma `Session` imutável (fd, streams e id); o leitor só lê, escreve e limpa se `session == sessionNow`. Sessão velha que acorda tarde não toca em mais nada.

### DNS mais firme e menos CPU

- As consultas passam a ser tratadas por um pool de 2 a 4 threads (fila de 128). Antes uma única thread lia o túnel e esperava o servidor DNS responder: uma consulta lenta segurava todas as outras e a fila do túnel enchia. Fila cheia agora descarta o pacote (o cliente repete) em vez de travar o resto.
- O DNS IPv6 da rede só entra na lista quando a rede tem endereço IPv6 global, e entra com pontuação menor. Um servidor `fec0::` inalcançável deixava de ser o preferido e de custar 1,2 s por consulta.
- O servidor que falhou continua marcado por 30 s mesmo quando o Android avisa que a rede mudou; antes cada aviso zerava o marcador e a próxima consulta pagava o mesmo timeout de novo.
- Endereços repetidos de redes diferentes são deduplicados, e os timeouts subiram para 1,5 s (preferido) e 1,2 s (reservas).

### Testado

- Emulador Android 14, APK de release instalado do zero: com o Chrome em **APPS FORA DA VPN**, `ping doubleclick.net` continua sem resposta e `example.com` continua resolvendo (o resto do aparelho segue protegido; o Chrome, por estar liberado, não é filtrado — é o comportamento pedido na lista).
- Oito `ACTION_RESTART` seguidos, com ping em paralelo: `tun0` não cai, o PID não muda e o bloqueio continua valendo depois da sequência.
- Simulação da falha de bind: com dados móveis como rede ativa (caso em que o `bindSocket` dava `EPERM`), a resolução voltou a funcionar e nenhum `Não foi possível fixar o DNS` aparece mais no log.
- CPU do app parado: 0,0%.

## Release 1.0.11

- APK assinado: `dist/SnoopBlocker-1.0.11.apk`
- Tamanho: `1.567.964` bytes (aprox. 1,50 MB)
- SHA-256: `0751B08B4ADABD128434BE03131A682EB98618361BEF54431613E68C71A89AE5`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.11` (versionCode `19`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.11>

## Novidades da 1.0.11

### Escolher um app não derruba mais a VPN

Relato: ao escolher um app na tela de apps, a VPN era desativada e o bloqueador parava de barrar anúncios.

- Antes, salvar a lista mandava `ACTION_STOP` para o serviço e, 900 ms depois, a tela pedia `ACTION_START`. Se o start chegasse antes de a parada terminar, o serviço caía no guarda `if (running || starting || reader.isAlive())` e ignorava o pedido: a proteção ficava desligada até alguém abrir o app de novo.
- Agora existe `ACTION_RESTART`: o próprio serviço incrementa uma geração, derruba a sessão antiga, espera a thread de leitura terminar e estabelece o túnel de novo **dentro do mesmo processo**. PID e `tun0` continuam de pé, e a proteção nunca aparece desligada na tela.
- O contador de geração (`generation`) invalida qualquer start antigo que ainda esteja rodando: um start atrasado não religa a VPN por cima de um STOP do usuário.

### APPS FORA DA VPN

O segundo defeito do relato era a semântica da única lista existente:

- A lista `APPS NA VPN` (`addAllowedApplication`) restringe o bloqueio a poucos apps — o resto do aparelho fica **sem** proteção. Quem marcava um app ali para "liberar" esse app obtinha o efeito contrário e via anúncios em todo o resto.
- Entrou o card **APPS FORA DA VPN** (`vpn_apps_exempt`, `addDisallowedApplication`): o app marcado passa direto, sem bloqueio, e todo o resto continua filtrado. É o caminho para banco, app de trabalho ou qualquer app que não funcione com a VPN ligada.
- O Android proíbe misturar `addAllowedApplication` e `addDisallowedApplication` na mesma VPN (`IllegalStateException`). Por isso salvar uma lista limpa a outra e avisa por Toast; o texto de cada cartão explica o que a lista faz.

### Outros consertos da revisão

- Teste de bloqueio: com `APPS NA VPN` preenchida o próprio Snoop fica fora do túnel, e o teste acusava **NÃO bloqueado** sem motivo. Agora avisa que o filtro de apps impede a verificação, e com a proteção desligada diz isso em vez de culpar o DNS.
- `blockDomain` (aba Liberadas) agora respeita as exceções: bloquear um domínio que está sob uma exceção não fazia efeito nenhum e ainda dizia "Bloqueado".
- O cartão de estatísticas passa a mostrar a contagem real de domínios carregada pela VPN em vez do número fixo do APK.
- Guarda extra entre `establish()` e a criação das threads: se um STOP chegar nesse intervalo, o túnel é fechado em vez de ficar meio aberto.

### Testado

- Emulador Android 14, APK de release instalado do zero: ao liberar o Chrome, o log mostra `Apps fora da VPN: 1 de 1 liberado(s)`, o PID continua o mesmo, `tun0` não cai e a tela mostra "1 app liberado da VPN. O resto continua bloqueado."
- Trocar para `APPS NA VPN` zera a lista de liberados e reinicia no mesmo processo (`Apps na VPN: 1 de 1 selecionado(s)`).
- `ping doubleclick.net` sem resposta e `example.com` resolvendo com a proteção ligada.

## Novidades da 1.0.10

### Leitor Snoop sem o atalho do Xerife Tech

- O atalho **Abrir o Xerife Tech** saiu da tela inicial do leitor. O campo de link, o botão **Abrir link**, a barra de progresso, voltar e recarregar continuam iguais.
- O leitor abre qualquer endereço colado, e o link compartilhado pelo Android continua caindo direto nele.

### A proteção não fica mais desligada depois de atualizar ou reiniciar

- Quando o Android ainda não confirmou a autorização da VPN no boot ou logo depois de uma atualização, o serviço tenta de novo por até 30 segundos antes de desistir, em vez de parar na primeira tentativa.
- Se a proteção já esteve ligada alguma vez, abrir o app religa a VPN sozinho (quando o Android pede a confirmação, a janela do sistema aparece na hora).
- O aviso **Reative a proteção** continua aparecendo quando o Android realmente precisa de uma nova autorização, e agora não marca mais a proteção como ativa sem o túnel estar de pé.

### TESTAR BLOQUEIO AGORA

- O card **DIAGNÓSTICO** ganhou um botão que resolve `pagead2.googlesyndication.com` na hora: **anúncios bloqueados · internet ok**, **NÃO bloqueado: o DNS está passando por fora da VPN** ou **sem resposta**.
- Serve para provar em 2 segundos se o bloqueio está de pé no aparelho, sem precisar abrir um site cheio de anúncios.

### Testado

- Emulador Android 14: atualização por cima da 1.0.9 com a VPN ligada, proteção religada sozinha; `tun0` de pé; `doubleclick.net` sem resposta e `example.com` resolvendo.
- Botão de teste: **anúncios bloqueados · internet ok** com a proteção ligada.
- Leitor aberto sem o atalho do Xerife Tech.

## Limites do bloqueio por DNS (leia antes de reclamar de popunder)

- O bloqueio do app é DNS: derruba o domínio do anúncio antes da página falar com ele. Funciona com banner, iframe, script externo e pop-up que busca algo fora.
- Não funciona quando o anúncio não depende de rede externa: um script inline do próprio site, um div criado pelo JavaScript da página, um overlay/muro de anti-adblock ou uma propaganda servida pelo mesmo domínio do conteúdo. Nesses casos o navegador do aparelho (Chrome, Edge) é que precisa de proteção.
- Exemplo real: no **skidrowreloaded.com** o primeiro clique cria um `div#dontfoid` transparente, fixo e do tamanho da tela (z-index 2147483647). O clique seguinte cai nesse div e abre um popunder em outra aba, e o link de download nunca abre. Como o script é inline, o DNS não tem o que bloquear: esse caso é do **Snoop Blocker para Chrome/Edge, versão 1.0.13**, que remove o div e barra o popunder. O Leitor Snoop também abre a página por dentro do app.
- Regra prática: app Android = anúncios que vêm de fora (rede de anúncio, rastreador, telemetria). Extensão do navegador = anúncios e sequestros de clique que a própria página cria.

## Novidades da 1.0.9

### Leitor Snoop

- Muitos sites com anti-adblock, como o Xerife Tech, não são resolvidos pelo DNS: o muro é um overlay criado pelo JavaScript da própria página. Com a VPN ligada o anúncio é bloqueado, mas o site pode insistir e cobrir o conteúdo.
- A 1.0.8 adiciona o **Leitor Snoop**: uma janela WebView dentro do app que abre o link, aplica a mesma correção da extensão Snoop Blocker 1.0.12 antes do site rodar e remove o overlay e o desfoque sem desligar a VPN.
- O leitor tem campo de link, atalho **Abrir o Xerife Tech** (removido na 1.0.10), barra de progresso, voltar e recarregar.
- O teclado fecha sozinho quando a página começa a carregar, em vez de cobrir metade do conteúdo.
- No Android, o leitor aparece no menu **Compartilhar** para links de texto (ex.: Compartilhar > Leitor Snoop). Também há o card **Leitor Snoop** na tela principal.
- Limitação: o leitor é uma janela própria; não altera o Chrome nem outros navegadores. O bloqueio por DNS continua sendo a proteção do dia a dia.

### Testado

- Emulador Android 14 com uma página local que simula o detector do MDP (CSP bloqueando scripts externos): o muro e o desfoque são removidos, e `window.adsbygoogle` fica disponível como array.
- Mantém as correções de dados móveis/IPv6/464XLAT e de consumo da 1.0.7.

## Novidades da 1.0.7

### Dados móveis da Vivo e redes IPv6/464XLAT

- A VPN é só de DNS e não tinha endereço IPv6. Sem `allowFamily(AF_INET6)`, o Android bloqueava todo o IPv6 dos apps enquanto a proteção estava ligada; em redes móveis que usam IPv6/464XLAT, como as da Vivo, isso derrubava os dados móveis.
- Agora o IPv6 que não é DNS segue pela rede de baixo normalmente. O bloqueio continua só nas consultas DNS.
- O DNS upstream passou a preferir a rede ativa, aceitar DNS IPv4 e IPv6 e usar servidores públicos de reserva fixados na rede móvel. Isso evita tentar o DNS antigo do Wi-Fi depois de trocar para o celular.
- Se o DNS preferido falhar, ele fica em espera por 30 segundos e as próximas consultas vão direto para uma alternativa, em vez de esperar de novo em cada consulta.

### Consumo e aquecimento depois de reiniciar

- As mudanças de rede são agrupadas: o app não recalcula o DNS várias vezes por segundo.
- A leitura da VPN aumenta a pausa ociosa de 20 ms para 50 ms, reduzindo o consumo quando não há consultas.
- Depois de reiniciar, se o Android revogar a autorização da VPN, o app mostra **Reative a proteção** e espera você tocar. Antes ele tentava estabelecer a VPN 30 vezes, uma a cada 10 segundos, mantendo o aparelho acordado e esquentando sem necessidade.
- Ao abrir o aviso, o pedido de autorização da VPN aparece na hora; aceite para voltar a proteger.

### Testado

- Emulador Android 14: dados móveis (3G) com a VPN ligada abrindo `google.com` e `example.com`.
- CPU do processo em 0% com a VPN ativa e após a tela de opções ficar ociosa.
- Reinício com a VPN autorizada: o app não entra em loop; quando o Android pede autorização de novo, o aviso aparece e o serviço fica parado em 0% de CPU.

## Release 1.0.6

- APK assinado: `dist/SnoopBlocker-1.0.6.apk`
- Tamanho: `1.555.406` bytes (aprox. 1,48 MB)
- SHA-256: `D8E9F5AA2A77A039C4582E41F63E334B5E9FA7922029249F40352958483E9BF4`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.6` (versionCode `14`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.6>

## Novidades da 1.0.6

### Diagnóstico: agora dá para ver se o DNS está passando pelo bloqueador

- Novo cartão **DIAGNÓSTICO** em MOSTRAR + OPÇÕES: consultas DNS recebidas, bloqueadas, DNS upstream em uso, estado do DNS privado do Android e quais apps estão filtrados.
- O status "Protegido" passa a mostrar quantas consultas DNS foram recebidas na sessão. Se ficar em 0 com a proteção ligada, o aparelho resolve nomes por fora do bloqueador (DNS privado, DNS seguro do Chrome ou outro app de VPN) — e nenhum anúncio é bloqueado.
- Quando o DNS privado do Android está configurado com um nome (por exemplo `dns.google`), o cartão mostra o nome em destaque e um botão que abre a tela de DNS privado para desligar.
- O cartão mostra também se a VPN está filtrada por apps e oferece o botão FILTRAR TODOS OS APPS para voltar ao padrão.

## Release 1.0.5

- APK assinado: `dist/SnoopBlocker-1.0.5.apk`
- Tamanho: `1.553.162` bytes (aprox. 1,48 MB)
- SHA-256: `BDBFFB0E540BB3A3912B2CFACE3CEDD96E06EAD794A8590B30A1876AECC4C06C`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.5` (versionCode `13`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.5>

## Novidades da 1.0.5

### Corrigido: o app fechava ao desativar ou reativar as notificações

- O sino recriava o canal de notificação da VPN com outra importância. Como o canal estava em uso pelo serviço em primeiro plano, o Android lançava `SecurityException: Not allowed to delete channel ... with a foreground service` e encerrava o app — a VPN caía junto e o bloqueio parava.
- Agora existem dois canais fixos: **Snoop Blocker VPN** (aviso normal) e **Snoop Blocker VPN (silencioso)** (importância mínima). O sino só troca de canal, sem apagar nada.
- O aviso da VPN é republicado no canal novo na hora; falhas de notificação viram log e nunca fecham o app.
- O canal antigo, da 1.0.4, só é removido com a proteção desligada, quando nenhum serviço em primeiro plano depende dele.

### Proteção mais resistente

- Se o sistema recusar a publicação do aviso, o serviço tenta um aviso de reserva antes de desistir, mantendo a VPN de pé.
- Abrir o app reaplica os canais e limpa o canal antigo, então o sino fica coerente em qualquer atualização.

## Release 1.0.4

- APK assinado: `dist/SnoopBlocker-1.0.4.apk`
- Tamanho: `1.552.706` bytes (aprox. 1,48 MB)
- SHA-256: `774530E59C91D6D1C816B30ED1994759000104E9FDE8A86B24D42DA70670BE92`
- Versão: `1.0.4` (versionCode `12`)
- Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.4>

## Novidades da 1.0.4

### Sino para ligar e desligar notificações

- No canto superior direito da tela inicial há um sino: sino normal significa notificações ligadas, sino riscado significa notificações desligadas.
- Com o sino riscado, a notificação da proteção não fica na gaveta e o canal da VPN é rebaixado para o mínimo; o toque alterna na hora, sem abrir configurações.

### Atalho fixo na gaveta

- Enquanto a proteção está desligada, a gaveta mantém uma notificação-atualização discreta com o botão para religar a proteção sem abrir o app.
- Quando você desativa as notificações pelo sino, esse atalho também desaparece da gaveta.

### Bloquear domínio pelo histórico

- O card **Últimas consultas** ganhou duas abas: **Bloqueadas** e **Liberadas**.
- Na aba **Liberadas**, cada domínio consultado tem o atalho **Bloquear**, que abre a confirmação com a opção de bloquear apenas o domínio ou também o domínio pai.
- O domínio confirmado entra em **Bloqueios personalizados** e passa a valer para os subdomínios.
- Domínios de rede reversa (`.arpa`) e locais (`.local`, `.lan`) são ignorados no histórico para não poluir a lista.

## Release 1.0.3

- APK assinado: `dist/SnoopBlocker-1.0.3.apk`
- Tamanho: `1.542.690` bytes (aprox. 1,47 MB)
- SHA-256: `C24EA29F99BBE274376AB19E74644D1A4BECF74D7E871D2E8B28C9AF052753A2`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.3` (versionCode `11`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.3>

O APK de debug **não** é publicado. A release usa a mesma keystore do Snoop Gallery para permitir atualização por cima das versões futuras.

## Novidades da 1.0.3

### Card de doações

- O card **Apoie o projeto** agora aparece logo abaixo de **MOSTRAR + OPÇÕES**, no espaço vazio da tela inicial.
- Visual alinhado ao card de doações do site Snoop App's: fundo em gradiente, QR Code Pix, botão roxo **Doar agora**, botão dourado **Copiar código Pix**, chave Pix e botão **Falar no Discord**.
- O QR Code abre em um diálogo ampliado, com opção de copiar o código Pix. O código copiado é o payload Pix completo, não apenas a chave.
- O botão do Discord abre o perfil `xsnoopx` no aplicativo ou navegador padrão.

## Correções da 1.0.2

### CPU, aquecimento e bateria

- O leitor da interface VPN não fica mais em loop quando o Android retorna leitura vazia; antes, uma leitura `0` podia consumir 100% de um núcleo sem parar.
- A notificação persistente passa a ser atualizada no máximo a cada 2 segundos. Antes, cada consulta bloqueada disparava uma atualização de notificação, o que pesava em páginas com muitos anúncios.
- O painel do app só atualiza o status enquanto a tela está visível; ao ir para segundo plano, a atualização periódica para.

### Proteção após atualização

- Se o APK for atualizado com a proteção ligada, o app reabre a VPN automaticamente em vez de ficar com o status “Desativado”.

### Diagnóstico de anúncios teimosos

- O texto de limitações agora explica que anúncios já carregados exigem force-stop do app/navegador e que o DNS seguro do Chrome (DoH) e o Private DNS do Android podem escapar do bloqueio.

## Correções da 1.0.1

### DNS acompanha a troca de rede

- O DNS de encaminhamento agora é escolhido entre as redes físicas reais (Wi-Fi/celular), ignorando a própria interface VPN.
- Ao conectar em outra Wi-Fi, sair do alcance ou trocar para dados móveis, o app atualiza os servidores DNS automaticamente.
- A consulta tenta os DNS físicos em ordem de prioridade e, se um não responder, usa o próximo. Isso evita que a VPN fique presa no DNS da rede anterior.
- O socket de DNS é preso à rede escolhida, para não consultar o servidor errado quando há Wi-Fi e celular ativos ao mesmo tempo.

### Wi-Fi com portal de login

- O Android não abre a página de portal (hotel, aeroporto, faculdade) enquanto uma VPN está ativa. O app agora explica o procedimento no card **Como funciona**: desligar a proteção, concluir o login e ligar de novo.
- As consultas de validação de internet (connectivitycheck.gstatic.com e connectivitycheck.android.com) não estão na lista de bloqueio.
- Os domínios principais do Spotify (api.spotify.com, spclient.wg.spotify.com, apresolve.spotify.com, dealer.spotify.com, open.spotify.com e accounts.spotify.com) também não estão bloqueados. O que impede o Spotify de carregar nessa situação é a Wi-Fi ainda sem login, não a lista.

## Novidades da 1.0.0

### Controle circular de proteção

- O antigo switch foi substituído por um botão circular grande no card **Status da proteção**.
- Desligado: anel roxo, ícone de power e **LIGAR PROTEÇÃO**.
- Ativo: anel verde, ícone de parar e **DESLIGAR PROTEÇÃO**.
- Iniciando/reiniciando: **CANCELAR**; falha: **TENTAR NOVAMENTE**.
- O status, a descrição e o botão ficam centralizados no card.

### Notificação em cápsula (opção D)

- Notificação persistente com layout `RemoteViews` próprio, no tema escuro do app.
- Mostra estado **Protegido**, texto **VPN local ativa**, contador de bloqueios, total de domínios e um botão circular para parar.
- Tocar no card abre o app; o botão de parar desliga a VPN sem abrir a tela.
- Canal `snoop_blocker_vpn`, importância baixa, sem badge e sem som.

### Atualização automática

- O app consulta `https://snoop-apps.pages.dev/updates.json` ao abrir e a cada 12 horas, quando **Atualização automática** está ligada.
- Compara `versionCode`, baixa o APK do site oficial, confere o SHA-256 e só então abre o instalador do Android.
- O Android **sempre** pede confirmação antes de instalar; não existe instalação silenciosa.
- O download vai para `cache/updates` e é servido por um `ContentProvider` próprio, sem AndroidX/FileProvider.
- A permissão `REQUEST_INSTALL_PACKAGES` é usada apenas para abrir o instalador.

### Base da versão

- Lista principal + suplemento com **206.534 domínios**, embutidos no APK.
- VPN local com TUN `10.111.222.2/32` + `fd10:111:222::2/128` e DNS virtual `10.111.222.1` + `fd10:111:222::1` (rotas só para os servidores virtuais); somente consultas DNS passam pelo app.
- Foreground service `specialUse`, notificação persistente, `START_STICKY` e `stopWithTask=false`.
- Reativação após boot/desbloqueio quando `auto_start=true`.
- Exceções e bloqueios personalizados por domínio e subdomínios.
- Seleção de apps que passam pela VPN.
- Histórico da sessão (até 100 domínios) e backup em texto das listas.
- Aviso e card de bateria/segundo plano.

## Como instalar

1. Baixe o APK na página do app ou no release do GitHub.
2. Abra o arquivo e permita a instalação de apps desconhecidos para o navegador/gerenciador de arquivos, se o Android pedir.
3. Abra o **Snoop Blocker**.
4. Aceite ou recuse a permissão de notificações (não é obrigatória para o bloqueio).
5. Na primeira abertura, responda ao aviso **Bateria e segundo plano**. **PERMITIR** evita que o Android encerre a VPN; **AGORA NÃO** deixa a liberação para depois.
6. Toque no botão circular **LIGAR PROTEÇÃO** e aceite a solicitação de conexão VPN do Android.
7. Use **MOSTRAR + OPÇÕES** para exceções, bloqueios personalizados, apps na VPN, histórico, bateria, atualizações e backup.

Para instalar por ADB:

```powershell
adb install -r "E:\Projects\SnoopBlockerAndroid\dist\SnoopBlocker-1.0.1.apk"
```

## Atualização automática: contrato do site

O app lê a chave `blocker-android` em `updates.json`:

```json
"blocker-android": {
  "name": "Snoop Blocker",
  "android": {
    "versionCode": 9,
    "versionName": "1.0.1",
    "url": "https://snoop-apps.pages.dev/downloads/SnoopBlocker-1.0.1.apk",
    "file": "SnoopBlocker-1.0.1.apk",
    "size": 1538094,
    "sha256": "73282f4e5701788f3c15c77ed295b593619eb07e258112350a427272f1eca819",
    "notes": "..."
  }
}
```

Para publicar uma versão nova, gere o APK com `versionCode` maior, suba o arquivo para `public/downloads/`, atualize `updates.json` e faça o deploy. O app só aceita o download se o SHA-256 bater.

## Build

Requisitos: JDK 17+ e Android SDK 35. Nesta máquina:

```powershell
$env:JAVA_HOME = "E:\Programas\tools\jdk-21"
$env:ANDROID_HOME = "E:\Programas\tools\android-sdk"
$env:ANDROID_SDK_ROOT = "E:\Programas\tools\android-sdk"
cd "E:\Programas\Projects\SnoopBlockerAndroid"
.\gradlew.bat :app:assembleRelease --no-daemon
```

Saída: `app\build\outputs\apk\release\app-release.apk`.

Para compilar a release assinada, crie `keystore.properties` na raiz (fora do Git):

```properties
storePassword=...
keyPassword=...
keyAlias=snoopgallery
storeFile=E:/Projects/SnoopBlockerAndroid/keystore/snoop-release.jks
```

O `.gitignore` já bloqueia `keystore.properties`, `keystore/`, `*.jks`, builds, imagens do emulador e artefatos de teste.

## Testes da 1.0.3

Emulador Android 14 (API 34), `emulator-5556`:

- Instalação da release assinada 1.0.3 (versionCode 11): OK.
- Card **Apoie o projeto** logo abaixo de **MOSTRAR + OPÇÕES**: OK.
- QR Code Pix visível no card e no diálogo ampliado: OK.
- **Doar agora** abriu o diálogo com QR e ação de copiar: OK.
- **Copiar código Pix** exibiu o aviso **Código Pix copiado!**: OK.
- **Falar no Discord** configurado para o perfil `xsnoopx`: OK.
- Layout em 1080 × 2340, sem corte nos botões, na chave ou no rodapé do card: OK.

## Testes da 1.0.1

Emulador Android 14 (API 34), `emulator-5556`:

- Instalação da release assinada 1.0.0 → 1.0.1: OK, dados e assinatura preservados.
- `apksigner verify`: APK Signature Scheme v2 válido, um signatário, RSA-4096: OK.
- VPN ativa: resolução de example.com e connectivitycheck.gstatic.com: OK.
- Bloqueio de ads.spotify.com: resposta unknown host com a VPN ativa: OK.
- Domínios principais do Spotify e de validação de portal: resolução normal com a VPN ativa: OK.
- Troca de Wi-Fi (desligar/ligar): o app recebeu as mudanças de rede e o DNS voltou a responder: OK.
- Tela desligada: controle roxo centralizado, **LIGAR PROTEÇÃO** e rodapé **VERSÃO 1.0.1**: OK.
- Tela ativa: anel verde, ícone quadrado de parar e **DESLIGAR PROTEÇÃO**: OK.
- Novo texto sobre portal de login no card **Como funciona**: OK.
- Atualização automática 1.0.0 → 1.0.1: aviso de versão, download, conferência SHA-256, confirmação do Android e reinício na 1.0.1: OK.
- Card **Atualizações** e verificação ao vivo: OK.

## Testes da 1.0.0

- Permissão de VPN do Android: OK.
- Notificação em cápsula visível na gaveta, com **Protegido**, **VPN local ativa**, contador, domínios e ação de parar: OK.
- Botão de parar da notificação encerrou a VPN e removeu a notificação: OK.
- Verificação ao vivo contra updates.json retornou **Você está na versão mais recente (1.0.0)**: OK.

## Limitações

- Bloqueio por **domínio/DNS**, não por elemento visual.
- Não remove anúncios internos do YouTube nem anúncios servidos pelo mesmo domínio do site.
- Apps com DoH por IP fixo podem escapar; endpoints DoH públicos conhecidos são bloqueados por nome.
- DNS via TCP ainda não é tratado; consultas UDP são o foco.
- O Private DNS do Android pode interferir; se necessário, deixe em Automático/Desligado.
- Em Wi-Fi com portal de login (hotel, aeroporto, faculdade), o Android exige desligar a VPN para concluir o login. O app orienta esse procedimento; não é possível abrir o portal por dentro da VPN.
- A seleção **Apps na VPN** lista apps com tela inicial.
- O histórico é apenas da sessão e fica em memória.
- A reativação após reiniciar depende do boot e das permissões de bateria do fabricante.
- A atualização é automática na verificação/download, mas a instalação sempre depende da confirmação do Android.
- Não substitui a extensão Snoop Blocker do Chrome; são mecanismos diferentes.

## Estrutura

- `app/src/main/java/com/xsnoopx/snoopblocker/` — atividade, serviço VPN, listas, backup, atualização e provider.
- `app/src/main/res/layout/notification_snoop.xml` — notificação em cápsula.
- `app/src/main/res/drawable/` — ícones, fundos e arte da marca.
- `app/src/main/assets/` — lista DNS embutida.
- `dist/` — APK final e capturas de teste (não versionados).