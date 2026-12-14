---
name: technical-memory
description: Recupera e registra decisões técnicas, problemas conhecidos, dependências, documentação e evidências verificáveis via MCP n8n opcional.
---

# Memória técnica

Use get_architecture_decisions/get_known_issues/get_project_dependencies somente quando uma consulta agregada não bastar. Identifique projeto, revisão, fonte, estado e data; inclua histórico explicitamente se necessário. Verifique conteúdo contra a versão real. Antes de qualquer gravação, solicite autorização específica e use o MCP de escrita separado (approved=true somente após consentimento). Registre fatos concisos com fonte, nunca conversas completas, segredos, dados pessoais ou informações corporativas não autorizadas. Para documentação, divida em trechos de até 8.000 caracteres com chave estável por origem e revisão. Para testes use economical-testing; associe comando, ambiente, SHA-256 de todos os inputs relevantes inclusive dirty/untracked, código de saída e contagem real. Não registre PASS sem evidência. Não substitua testes obrigatórios por memória. Se o MCP não estiver configurado, use ADRs e evidências locais sem bloquear o trabalho.
