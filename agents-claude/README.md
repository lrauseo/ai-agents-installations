# Claude Code

Copie `.claude/agents/*.md` para `~/.claude/agents/` (global) ou `.claude/agents/` (projeto). Copie skills compartilhadas para `~/.claude/skills/` ou `.claude/skills/`. Não substitua configurações existentes.

Abra o terminal na raiz do projeto, execute `claude --agent orquestrador` e envie objetivo, escopo e critérios de aceite. Confira os agentes com `/agents`. No Desktop use a aba Code local; em IDEs use Claude Code ou terminal integrado. Veja [instalação geral](../README.md).

Os 18 perfis reproduzem os papéis do Codex: orquestrador, três Git Managers, quatro Planners, quatro Implementers, quatro Reviewers e dois árbitros. LOW usa Haiku; MEDIUM/HIGH usa Sonnet; CRITICAL usa Opus. Orquestrador usa Sonnet. São aliases nativos, não versões fixas. Especialistas não delegam; planners e árbitros têm ferramentas de leitura; reviewers também podem executar verificações com Bash sem editar o código. As permissões da sessão continuam aplicáveis; a restrição de Bash a leitura é uma instrução, não sandbox.

Valide descoberta e roteamento em projeto descartável antes de aplicar em produção. [Documentação](https://code.claude.com/docs/en/sub-agents).
