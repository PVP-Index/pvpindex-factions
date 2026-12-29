---
title: Relations
parent: Features
nav_order: 8
---

# Relations

Commands:

- Set relation: `/f relation <faction> <ally|truce|enemy|neutral>`
- List: `/f relation list`
- Wishes: `/f relation wishes`

Notes:

- Self-target relation changes are blocked.
- Relation data is used by territory and combat protection behavior.
- An alliance grants access only when both factions have set it.
- Mutual allies may build in each other's claims (`factions.protection.allies.build`) but cannot open or
  break containers there unless `factions.protection.containers.allow-allies` is enabled.
