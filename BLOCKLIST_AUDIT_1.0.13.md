# Auditoria da Snoop Lista — 1.0.13

Data: 2026-12-10

## Objetivo

Testar a lista antes de compilar, remover duplicados/redundâncias e fechar lacunas
de anúncios e rastreadores sem bloquear serviços essenciais inteiros.

> Não existe teste honesto de “todos os sites da internet”: sites mudam os
> domínios de anúncios por país, campanha, consentimento e leilão em tempo real.
> A auditoria usa benchmarks públicos de hosts populares/móveis, uma amostra
> curada de redes de anúncios e uma amostra de domínios essenciais que não devem
> ser bloqueados. O teste final continua sendo no aparelho, nos apps/sites reais.

## Resultado

- Lista principal: **205.464** domínios.
- Lista suplementar: **1.070** domínios.
- Total embutido: **206.534** domínios.
- Duplicados exatos: **0**.
- Entradas redundantes por domínio pai já presente: **0**.
- Sintaxe inválida de domínio: **0**.
- Cobertura perdida ao minimalizar a lista antiga: **0** domínios.
- Removidas **863** entradas da lista principal que já eram cobertas por um
  domínio pai presente na lista principal ou suplementar.

## Benchmarks

A regra do app foi respeitada na comparação: uma entrada pai bloqueia também
os subdomínios.

| Conjunto | Antes | Depois | Observação |
| --- | ---: | ---: | --- |
| d3Host popular hosts | 116/131 (88,55%) | 131/131 (100%) | Lacunas eram principalmente telemetria de fabricantes e serviços de busca/redes sociais. |
| AdAway default blocklist | 5.258/6.540 (80,40%) | 6.534/6.540 (99,91%) | 6 hosts funcionais foram deixados de fora de propósito. |
| Redes de anúncios curadas | 135/161 (83,85%) | 150/161 (93,17%) | Restantes incluem APIs/serviços amplos que não devem ser bloqueados por pai. |
| Domínios essenciais amostrados | 0/73 bloqueados | 0/73 bloqueados | serviços de busca, loja de apps, vídeo, mensagens, redes sociais, streaming, música, jogos, código, bancos/Pix, governo, comércio e notícias BR. |

Hosts do benchmark AdAway deixados de fora por risco de quebra funcional:
`auth.follow-apps.com`, `entitlements.jwplayer.com`,
`community.service.signalr.net`, `auth.split.io`, `sdkgw.us1.twilio.com` e
`api.player.xcal.tv`.

## Fontes e licenças

- AdAway default blocklist — hosts exatos ausentes foram incorporados à lista
  suplementar. Licença indicada no arquivo: **CC BY 3.0**.
  Fonte: https://github.com/AdAway/adaway.github.io
- d3Host/d3ward — usado como benchmark de hosts populares; lacunas pontuais
  foram tratadas como domínios individuais, sem reproduzir a lista.
  Fonte: https://github.com/d3ward/toolz
- Listas GPL/CC BY-NC-SA de terceiros não foram copiadas para o projeto.
- Um resolvedor público de filtragem foi consultado pontualmente como
  referência de comportamento; o modo reforçado usa o resolvedor, não uma
  cópia da lista dele.

## Limites conhecidos do bloqueio por DNS

- Anúncios servidos pelo mesmo domínio do conteúdo não são separáveis por DNS.
- Apps com DoH por IP fixo, IP direto ou SDK que já baixou o anúncio podem escapar.
- DNS privado do Android com hostname pode passar por fora da VPN local.
- Bloqueio por DNS não remove espaços vazios nem faz filtragem cosmética.
- Para ser “o melhor” no uso real, a lista precisa continuar sendo atualizada e
  testada no aparelho; tamanho sozinho não garante qualidade e excesso gera quebra.

## Verificação repetível

Rode:

```sh
python3 scripts/check_blocklist.py
```

O verificador confere duplicados, redundâncias por pai, sintaxe, total e uma
amostra de hosts que devem bloquear e de serviços essenciais que não devem bloquear.
