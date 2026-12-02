# Snoop Blocker 1.0.7

- APK assinado: `dist/SnoopBlocker-1.0.7.apk`
- Tamanho: `1.556.694` bytes (aprox. 1,48 MB)
- SHA-256: `E2F34FADF230777592196406DE44A53E9D6D7C4E40AF0DFA3DC445E84E9D5732`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.7` (versionCode `15`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.7>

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

