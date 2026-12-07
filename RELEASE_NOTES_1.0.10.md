# Snoop Blocker 1.0.10

- APK assinado: `dist/SnoopBlocker-1.0.10.apk`
- Tamanho: `1.565.704` bytes (aprox. 1,49 MB)
- SHA-256: `17FB4D43B1B9FF1F2C6FA534016474F55410E08D7C4AECDF5E45F1B80C0F52DC`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.10` (versionCode `18`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.10>

## Leitor Snoop sem o atalho do Xerife Tech

- O atalho **Abrir o Xerife Tech** saiu da tela inicial do leitor.
- Continuam iguais o campo de link, o botão **Abrir link**, a barra de progresso, voltar e recarregar.
- Qualquer link colado abre no leitor, inclusive os compartilhados pelo menu Compartilhar do Android.

## A proteção não fica mais desligada depois de atualizar ou reiniciar

- No boot e logo depois de uma atualização, o Android pode demorar alguns segundos para confirmar a autorização da VPN. Antes de desistir, o serviço tenta de novo por até 30 segundos (7 tentativas, 5 segundos entre elas).
- Abrir o app religa a proteção sozinho quando ela já esteve ligada alguma vez; se o Android pedir a confirmação, a janela do sistema aparece na hora.
- O serviço não marca mais a proteção como ativa quando o túnel não está de pé: o aviso **Reative a proteção** continua aparecendo só quando o Android realmente precisa de uma nova autorização.

## TESTAR BLOQUEIO AGORA

- O card **DIAGNÓSTICO** ganhou um botão que resolve `pagead2.googlesyndication.com` na hora e mostra o resultado:
  - **anúncios bloqueados · internet ok** (verde) — o DNS está passando pelo bloqueador.
  - **NÃO bloqueado: o DNS está passando por fora da VPN** (vermelho) — DNS privado, DNS seguro do Chrome ou outro app de VPN.
  - **sem resposta: proteção desligada ou sem internet** (laranja).
- Serve para confirmar o bloqueio em segundos, sem abrir um site cheio de anúncios.

## Testado

- Emulador Android 14: instalação por cima da 1.0.9 com a VPN ligada; a proteção religou sozinha e o `tun0` subiu.
- `doubleclick.net` sem resposta e `example.com` resolvendo com a proteção ligada.
- Botão TESTAR BLOQUEIO AGORA: **anúncios bloqueados · internet ok**.
- Leitor Snoop aberto sem o atalho do Xerife Tech.
- Mantém as correções de dados móveis/IPv6/464XLAT da 1.0.7 e o Leitor Snoop da 1.0.9.
