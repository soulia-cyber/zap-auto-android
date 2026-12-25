# Zap Peças Auto

App Android que responde sozinho quem te chama no WhatsApp. Ele consulta o preço da peça na Nova Peças e cobra **preço × 2 + R$ 50** (você muda isso no app).

## Como funciona
- O app lê a notificação da mensagem do cliente. Não mexe na tela e não abre o WhatsApp.
- Ele espera o cliente terminar de escrever (20 segundos, você ajusta).
- A IA grátis do Google (Gemini) escreve a resposta. Quando o cliente pergunta preço, a IA consulta o fornecedor.
- A resposta sai pelo botão "Responder" da própria notificação.
- Se o cliente escrever **ATENDENTE**, pedir algo de pagamento ou reclamar, a IA para de responder aquela pessoa por 12 horas e te avisa.
- **Trava de segurança:** se a resposta tiver um preço que não veio da consulta, nada é enviado e você recebe um aviso.

## Instalar
1. Baixe o `ZapPecasAuto.apk` na página **Releases** do repositório no GitHub.
2. Abra o arquivo e permita instalar de fontes desconhecidas. Se o Play Protect avisar, toque em "Instalar mesmo assim".
3. Abra o app e siga as permissões. No Android 13 ou mais novo, se aparecer "configuração restrita": Configurações → Apps → Zap Peças Auto → ⋮ → **Permitir configurações restritas**.
4. Crie a chave grátis em https://aistudio.google.com/apikey e cole no app.
5. Preencha a loja, toque em **Testar resposta** e, se gostar, ligue o atendimento.

## Limites
- Só texto: o app não ouve nem manda áudio (pede com gentileza para o cliente escrever).
- O celular precisa ficar ligado, com internet. As notificações do WhatsApp precisam estar ativadas.
- É um método não oficial. O risco de bloqueio é baixo porque o app só responde quem te chamou, mas não é zero.

## Gerar uma nova versão
Cada envio para a branch `main` gera um APK novo automaticamente (GitHub Actions → Releases).
