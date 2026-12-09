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

1. Criar o projeto no Firebase Console com o pacote `br.com.vipdesk.mobile`.
2. Baixar `google-services.json` para `app/` (o plugin só é aplicado quando o
   arquivo existe; sem ele o app roda sem push).
3. No servidor do api-v2: `FCM_SERVICE_ACCOUNT_JSON` (ou `FCM_SERVICE_ACCOUNT_PATH`)
   com a conta de serviço do projeto Firebase, e a migration `mobile_devices`.
4. Teste: `POST /api/v1/user/me/mobile-devices/test` com o token do usuário.

## Dependências no backend e no web

| Recurso | Repositório | Branch |
|---|---|---|
| Push no celular (FCM, canal `mobile`) | api-v2 | `feat/mobile-push` |
| SSO no app (retorno `vipdesk://`) | api-v2 | `feat/mobile-sso` (env opcional `SSO_MOBILE_RETURN_URIS`) |
| Coluna "Celular" nas preferências | vipdesk-front | `feat/preferencia-celular` |

O app funciona sem essas branches: a tela de notificações avisa que o push
ainda não está ativo, e o SSO só funciona depois do deploy.
