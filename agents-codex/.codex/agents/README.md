# Agentes Codex — Variantes fixas (recomendado)

Instale apenas uma edição. Faça backup dos TOML atuais em `$HOME/.codex/agents` (ou `.codex/agents` no projeto). Copie os TOML desta pasta para o destino; não remova agentes não relacionados. Ao trocar de edição, retire as variantes deste pacote anterior para evitar ambiguidades. Abra uma nova sessão e confirme que os nomes aparecem.

| Arquivo | Nome | Modelo | Esforço |
|---|---|---|---|
| git-manager-complex.toml | git_manager_complex | gpt-6.2-sol | high |
| git-manager-critical.toml | git_manager_critical | gpt-6.2-astra | xhigh |
| git-manager.toml | git_manager | gpt-6.2-sol | low |
| implementer-critical-complexity.toml | implementer_critical_complexity | gpt-6.2-astra | xhigh |
| implementer-high-complexity.toml | implementer_high_complexity | gpt-6.2-sol | high |
| implementer-low-complexity.toml | implementer_low_complexity | gpt-6.2-sol | low |
| implementer.toml | implementer | gpt-6.2-sol | medium |
| orquestrador.toml | orquestrador | gpt-6.2-sol | medium |
| planner-critical-complexity.toml | planner_critical_complexity | gpt-6.2-astra | xhigh |
| planner-high-complexity.toml | planner_high_complexity | gpt-6.2-astra | high |
| planner-low-complexity.toml | planner_low_complexity | gpt-6-luna | low |
| planner.toml | planner | gpt-6.2-sol | medium |
| review-arbiter-critical.toml | review_arbiter_critical | gpt-6.2-astra | xhigh |
| review-arbiter.toml | review_arbiter | gpt-6.2-astra | high |
| reviewer-critical-complexity.toml | reviewer_critical_complexity | gpt-6.2-astra | xhigh |
| reviewer-high-complexity.toml | reviewer_high_complexity | gpt-6.2-astra | high |
| reviewer-low-complexity.toml | reviewer_low_complexity | gpt-6.2-sol | low |
| reviewer.toml | reviewer | gpt-6.2-sol | medium |

## Validação operacional (a executar no seu Codex)
1. Confira descoberta dos papéis e modelos disponíveis no seu plano/versão.
2. Solicite uma mudança de label em repositório de teste, sem branch/commit/PR; confirme LOW, planejamento, implementação, revisão independente e gates.
3. Solicite planejamento de mudança de autenticação (sem editar); confirme HIGH ou CRITICAL conforme risco.
4. Confira modelo/esforço nos metadados disponíveis; se ausentes, não trate configuração como execução comprovada.
5. Simule indisponibilidade de uma variante/override: deve reportar BLOCKED ou fallback permitido, sem repetir automaticamente.

Validação realizada: parsing TOML com Python tomllib e unicidade dos nomes em cada edição. Não houve execução real no Codex, teste de disponibilidade de modelos, nem medição de consumo.

Referências: https://learn.chatgpt.com/docs/agent-configuration/subagents e https://developers.openai.com/api/docs/guides/model-selection
