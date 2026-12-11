# Copilot multimodelo — custo-benefício

Substitui somente a versão Copilot anterior; Codex permanece intacto. 24 agentes: os 18 originais e 6 variantes de diversidade/escalonamento. Preserve backup. Extraia na raiz do projeto ou copie os .agent.md para o local User indicado por Chat: Open Customizations > Agents.

## Modelos

Preferências ordenadas com model-policy: required. No Copilot, a primeira opção disponível é usada ao selecionar o agente; isso não garante que a delegação respeite o mesmo modelo. Confirme IDs e reasoning-effort via autocomplete do harness Copilot; os IDs abaixo constam na referência CLI, mas disponibilidade no VS Code depende da conta. Se task expuser seleção por chamada, use-a conforme a política; não assuma suporte. High foi escolhido para perfis críticos em vez de xhigh para evitar depender de suporte uniforme entre fornecedores. A lista não é um roteador de preços em tempo real.

| Agente | Modelos em ordem | Esforço pretendido |
|---|---|---|
| `git_manager_complex` | gpt-6.1-terra → claude-sonnet-5.5 → gpt-6.2-sol | high |
| `git_manager_critical` | claude-opus-5.5 → gpt-6.2-astra | high |
| `git_manager` | gpt-6-luna → claude-haiku-5.5 → gemini-3.8-flash | low |
| `implementer_critical_complexity` | claude-opus-5.5 → gpt-6.2-astra | high |
| `implementer_high_complexity` | gpt-6.2-sol → gpt-5.3-codex → claude-sonnet-5.5 | high |
| `implementer_low_complexity` | claude-haiku-5.5 → gpt-6-luna → gemini-3.8-flash | low |
| `implementer` | claude-sonnet-5.5 → gpt-6.2-sol → gpt-5.3-codex | medium |
| `orquestrador` | claude-sonnet-5.5 → gpt-6.2-sol | medium |
| `planner_critical_complexity` | claude-opus-5.5 → gpt-6.2-astra | high |
| `planner_high_complexity` | claude-sonnet-5.5 → gpt-6.2-sol | high |
| `planner_low_complexity` | gpt-6-luna → claude-haiku-5.5 → gemini-3.8-flash | low |
| `planner` | gpt-6.1-terra → gemini-3.8-flash → claude-sonnet-5.5 | medium |
| `review_arbiter_critical` | claude-opus-5.5 → gpt-6.2-astra | high |
| `review_arbiter` | gpt-6.2-sol → claude-sonnet-5.5 → claude-opus-5.5 | high |
| `reviewer_critical_complexity` | gpt-6.2-astra → claude-opus-5.5 | high |
| `reviewer_high_complexity` | claude-sonnet-5.5 → gpt-6.2-sol → claude-opus-5.5 | high |
| `reviewer_low_complexity` | gpt-6-luna → claude-haiku-5.5 → gemini-3.8-flash | low |
| `reviewer` | gpt-6.2-sol → claude-sonnet-5.5 | medium |
| `reviewer_low_alternate` | claude-haiku-5.5 → gemini-3.8-flash | low |
| `reviewer_alternate` | claude-sonnet-5.5 → gpt-6.2-sol | medium |
| `reviewer_high_alternate` | gpt-6.2-sol → claude-sonnet-5.5 | high |
| `reviewer_critical_alternate` | claude-opus-5.5 → gpt-6.2-astra | high |
| `implementer_critical_premium` | gpt-6.2-astra | high |
| `planner_critical_premium` | gpt-6.2-astra | high |

## Tarifas de referência (USD/1M tokens, faixa padrão, 08/12/2026)

| Modelo | Entrada | Saída |
|---|---:|---:|
| GPT-6 Luna | 0.10 | 0.50 |
| Claude Haiku 5.5 | 0.10 | 0.50 |
| Gemini 3.8 Flash | 0.75 | 3.75 |
| GPT-6.1 Terra | 1.00 | 5.00 |
| GPT-6.2 Sol | 2.00 | 10.00 |
| Claude Sonnet 5.5 | 2.00 | 10.00 |
| GPT-5.3-Codex | 1.75 | 14.00 |
| Claude Opus 5.5 | 4.00 | 20.00 |
| GPT-6.2 Astra | 8.00 | 40.00 |

Flash: promoção até 31/12/2026. Cache e contexto longo podem alterar preços. Planos anuais legados podem cobrar por multiplicador. Compare custo real por tarefa aprovada, não somente preço por token. Nenhuma economia foi medida.

## Teste operacional

1. Selecione Copilot, confirme os 24 agentes e IDs pelo autocomplete. Verifique `task` na lista de ferramentas do orquestrador.
2. Ative `chat.subagents.showCreditUsage` nas configurações do VS Code para acompanhar créditos quando suportado.
3. Execute tarefa LOW controlada; verifique modelo real, gates, revisão e custo.
4. Repita com tarefa HIGH/CRITICAL em ambiente seguro; confirme fallback, revisão independente e contadores.
5. Compare créditos por tarefa aprovada com a versão anterior; ajuste preferências com evidência.

Validação local: YAML, nomes, referências, ZIP. Sem execução no ambiente Copilot do usuário.

## Fontes
- https://code.visualstudio.com/docs/agents/reference/custom-agent-file-reference
- https://code.visualstudio.com/docs/agents/run/subagents
- https://docs.github.com/en/copilot/reference/copilot-billing/models-and-pricing
- https://docs.github.com/en/copilot/reference/copilot-cli-reference/cli-command-reference
