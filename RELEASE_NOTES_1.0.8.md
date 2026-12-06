# Snoop Blocker 1.0.8

- APK assinado: `dist/SnoopBlocker-1.0.8.apk`
- Tamanho: `1.564.756` bytes (aprox. 1,49 MB)
- SHA-256: `63DCB4FBF00B4244773697E950E38731F4BD3B490F3904B8021C60B243B38B97`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.8` (versionCode `16`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.8>

## Leitor Snoop

- Sites com anti-adblock, como o Xerife Tech, não são resolvidos só pelo DNS: o muro é um overlay criado pelo JavaScript da página. Com a VPN ligada o anúncio é bloqueado, mas o site pode insistir e cobrir o conteúdo.
- O Leitor Snoop é uma janela WebView dentro do app que abre o link, aplica a correção da extensão Snoop Blocker 1.0.12 antes do site rodar e remove o overlay e o desfoque sem desligar a VPN.
- Tem campo de link, atalho **Abrir o Xerife Tech**, barra de progresso, voltar e recarregar.
- Aparece no menu **Compartilhar** do Android para links de texto e no card **Leitor Snoop** da tela principal.
- Limitação: o leitor é uma janela própria; não altera o Chrome nem outros navegadores. O bloqueio por DNS continua sendo a proteção do dia a dia.

## Testado

- Emulador Android 14 com uma página local que simula o detector do MDP (CSP bloqueando scripts externos): o muro e o desfoque são removidos, e `window.adsbygoogle` fica disponível como array.
- Mantém as correções de dados móveis/IPv6/464XLAT e de consumo da 1.0.7.
