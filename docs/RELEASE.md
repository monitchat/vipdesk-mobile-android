# Release do VipDesk Mobile (Play Store)

## Assinatura

O release é assinado com a **upload key** (Play App Signing). Os dados ficam em
`local.properties`, que não vai para o git:

```
VIPDESK_UPLOAD_STORE_FILE=/caminho/vipdesk-upload.jks
VIPDESK_UPLOAD_STORE_PASSWORD=...
VIPDESK_UPLOAD_KEY_ALIAS=vipdesk-upload
VIPDESK_UPLOAD_KEY_PASSWORD=...
```

Sem essas chaves o release sai sem assinatura. Guarde uma cópia do `.jks` e da
senha em local seguro: se a upload key se perder, a Play Store permite trocar,
mas exige um pedido ao suporte.

## Versão

`app/build.gradle.kts`: `versionCode` precisa subir a cada envio para a Play
Store; `versionName` é o que o usuário vê (ex.: `1.0.0`).

## Gerar

```
./gradlew :app:testDebugUnitTest      # testes unitários
./gradlew :app:bundleRelease          # app/build/outputs/bundle/release/app-release.aab
```

O release usa R8 (minificação). As regras em `app/proguard-rules.pro` mantêm os
modelos do Gson/Retrofit; ao criar um modelo de API fora de `data/model`, inclua
uma regra para ele.

## Push (FCM)

1. Criar o projeto no Firebase Console com o pacote `chat.vipdesk.mobile`.
2. Baixar `google-services.json` para `app/` (o plugin só é aplicado quando o
   arquivo existe; sem ele o app roda sem push).
3. No servidor do api-v2: `FCM_SERVICE_ACCOUNT_JSON` (ou `FCM_SERVICE_ACCOUNT_PATH`)
   com a conta de serviço do projeto Firebase, e a migration `mobile_devices`.
4. Teste: `POST /api/v1/user/me/mobile-devices/test` com o token do usuário.

## Identificador do app

O `applicationId` é `chat.vipdesk.mobile` (domínio vipdesk.chat ao contrário).
Ele não pode mudar depois da publicação na Play Store nem do registro no
Firebase. O pacote do código (`namespace`, `br.com.vipdesk.mobile`) é interno e
não aparece para o usuário.

## Dependências no backend e no web

| Recurso | Repositório | Branch |
|---|---|---|
| Push no celular (FCM, canal `mobile`) | api-v2 | `feat/mobile-push` |
| SSO no app (retorno por App Link `https://api.vipdesk.chat/sso/app`) | api-v2 | `feat/mobile-sso` (env opcional `SSO_MOBILE_RETURN_URIS`) |
| Coluna "Celular" nas preferências | vipdesk-front | `feat/preferencia-celular` |

O app funciona sem essas branches: a tela de notificações avisa que o push
ainda não está ativo, e o SSO só funciona depois do deploy.

### App Link do SSO (assetlinks.json)

O login SSO volta para o app por `https://api.vipdesk.chat/sso/app`, um App Link
verificado: o Android só entrega o link ao app se o domínio publicar
`/.well-known/assetlinks.json` com a impressão SHA-256 do certificado que assinou
o APK instalado. O arquivo está em `api-v2/public/.well-known/assetlinks.json`
(branch `feat/mobile-sso`) com a chave de upload e a de debug.

Ao publicar na Play Store com o *Play App Signing*, o APK que chega ao usuário é
assinado pela chave do Google, não pela de upload. Antes de liberar a versão:

1. Play Console → o app → *Configuração* → *Integridade do app* → *Assinatura de apps*.
2. Copie o "Certificado da chave de assinatura de apps" (SHA-256).
3. Acrescente essa impressão ao array `sha256_cert_fingerprints` do assetlinks.json e faça o deploy.
4. Confira: `adb shell pm get-app-links chat.vipdesk.mobile` deve mostrar `api.vipdesk.chat: verified`.

Sem esse passo o SSO abre o link no navegador em vez de voltar ao app.
