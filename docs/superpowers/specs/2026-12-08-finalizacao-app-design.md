# Finalização do VipDesk Mobile antes da publicação

## Intenção
Fechar todas as pendências do app (Android/Compose) em relação ao design
(`design_handoff_vipdesk_mobile/README.md`) antes da primeira publicação na Play Store.
O usuário acompanha por prints a cada etapa.

## Fora do escopo
- Telas públicas 36–39 (portal, canal confidencial, NPS, bio link): são do cliente final,
  sem login, servidas pelo `vipdesk-front` no subdomínio.
- Troca de senha dentro do app: o link do e-mail continua abrindo o web.

## Blocos (ordem de execução)

### 1. Ações do app com backend pronto
- **Esqueci a senha:** sheet com e-mail → `POST auth/requestPasswordResetLink`.
- **Filtro de tickets:** o botão de filtro abre sheet (status, departamento, prioridade).
- **Swipe em conversas:** direita = assumir, esquerda = arquivar.
- **Seleção em massa em tickets:** long-press ativa barra com Atribuir / Status / Fechar
  (`ticket/setTicketOwner` e `setTicketStatus` com `data` = ids separados por vírgula).
- **Áudio no chat:** segurar o microfone grava; envia por `conversation/{id}/voiceMessage`.
- **QR do WhatsApp em Canais:** lista de canais + `whatsapp/createQrCode`, QR com expiração e "Gerar novo".
- **Cadastro self-service (tela 07):** 3 passos nativos usando `auth/register` + `auth/company`.

### 2. Offline
Barra persistente "Sem conexão" (ConnectivityManager) e fila de envio de mensagens com retry
exponencial; mensagens pendentes aparecem no chat como "aguardando envio".

### 3. Wizard de campanha
Stepper 4 passos (Público · Mensagem · Agendamento · Revisão) sobre a API de campanhas existente
(`campaing`), com prévia estilo WhatsApp e variáveis `{{n}}` mapeadas a campos do contato.

### 4. Push via FCM (app + `api-v2` + ajuste no `vipdesk-front`)
Regra central: **o celular avisa nos mesmos casos em que o web mostraria o pop-up**, com os mesmos
destinatários e parâmetros da empresa — nenhuma regra nova de destinatário.
- Destinatários e gatilhos existentes:
  - Mensagem nova: `NotifyConversationUsers` (visibilidade por departamento/conta, admin vê tudo),
    gated por `parameters.notify_new_messages`.
  - Notificações do sino: listener `SendWebPushForNotification` (`NewNotificationCreated::recipientsFor`).
  - Avisos gerados hoje só no navegador (SLA, ticket atribuído com `notify_new_tickets`, chat
    interno, chat entre empresas, discador): envio passa a sair do servidor copiando a regra do front.
- **Canal separado `mobile`** em `User::NOTIFICATION_CHANNELS` (ao lado de bell/push/sound), por
  categoria; ausente = ligado; master `notifications_enabled` desliga tudo. Editável no app
  (Perfil → Notificações) e numa coluna "Celular" no card de preferências do web.
- Tabela de aparelhos (usuário, empresa, token FCM, plataforma); app registra no login e remove no
  logout. **Sessão encerrada (manual ou logout automático por inatividade) = sem push** para o
  aparelho, como o web, que só avisa com sessão aberta.
- Envio: FCM HTTP v1 com conta de serviço, em job na fila do Web Push; falha nunca derruba o fluxo.
- App: uma notificação por conversa (atualizada a cada mensagem); some dos outros aparelhos quando
  alguém assume (data message silenciosa); tela bloqueada mostra só nome + "Nova mensagem";
  toque abre a conversa/ticket; com o app aberto vale o aviso do socket, sem duplicar.
- Depende do usuário: projeto Firebase, `google-services.json` e chave da conta de serviço no servidor.

### 5. SSO no app
Custom Tab abre `v1/auth/sso/{slug}/redirect`. Hoje o handoff volta para `/sso-complete` do site;
o `api-v2` passa a aceitar retorno para o app (esquema próprio) com verificador estilo PKCE que só o
app conhece, e o app troca o handoff em `v1/auth/sso/exchange`.

### 6. Release
`signingConfig` de release (keystore fora do repo, senhas via `local.properties`/env),
`versionCode`/`versionName` reais, testes unitários dos pontos de lógica (fila offline, regras de
agrupamento de notificação, parsers) e build `bundleRelease` verificado.

## Decisões do usuário
- Push via FCM (não socket em segundo plano).
- Destinatários = configuração existente do VipDesk.
- Preferência do celular separada do web.

## Calls do builder
- Telas públicas fora do app; cadastro self-service nativo; SSO com esquema próprio + verificador.
