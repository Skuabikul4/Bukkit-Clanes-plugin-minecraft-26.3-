# Clanes

Plugin de clanes para **PaperMC 26.3 (build 277+)**, Java 25. Todos los menús usan los
**diálogos nativos de Paper** (cuadros de texto y botones, como SparkLogin): no piden nada por el chat.

## Compilar (GitHub)
1. Sube esta carpeta a un repositorio.
2. GitHub Actions compila solo (`.github/workflows/build.yml`) y deja el `.jar` en *Actions → Build → Artifacts*.
3. Copia `Clanes-1.0.0.jar` a `plugins/`.

Local: `mvn clean package` con JDK 25.

## Comandos
`/clan`, `/clanes` y `/clans` son lo mismo.

| Comando | Qué hace |
|---|---|
| `/clan` | Sin clan: **invitaciones recibidas y lista de clanes** para unirte a uno. Con clan: **menú de navegación** |
| `/clan create [id] [nombre visual]` | Crear un clan (sin argumentos abre el menú de creación con identificador + nombre visual). Es la única forma de crear |
| `/clan members` | Menú de miembros: ascender/degradar (Mod, Admin, Co-líder), expulsar, transferir el trono |
| `/clan invite [jugador]` | Invitar (sin argumentos abre el menú con lista de jugadores) |
| `/clan invites` | Invitaciones recibidas (aceptar/rechazar) |
| `/clan settings` | Nombre visual, descripción y clan abierto/por invitación |
| `/clan info [id]` | Información de un clan |
| `/clan list` | Lista de clanes (paginada) |
| `/clan join <id>` | Unirse a un clan abierto |
| `/clan leave` / `/clan disband` | Salir / disolver (el líder pide escribir el ID para confirmar) |
| `/clan reload`, `/clan forcedisband <id>` | Administración (`clanes.admin`) |

## Nombre visual
Admite `&a`, `&l`, etc. (estilo Vault), `&#RRGGBB`, `&x&R&R&G&G&B&B` y `#RRGGBB` suelto.
El **identificador** es interno (minúsculas, letras/números/_) y no se puede cambiar.

## Rangos
Miembro < Mod < Admin < Co-líder < Líder (trono).
- Solo puedes expulsar o cambiar el rango a alguien de rango **menor** al tuyo.
- Solo puedes dar rangos **menores** al tuyo: Admin da hasta Mod, Co-líder hasta Admin, Líder hasta Co-líder.
- Los rangos mínimos para invitar, expulsar, gestionar rangos y editar ajustes se cambian en `config.yml`.
- Transferir el trono: el líder pasa a Co-líder.

## PlaceholderAPI
Se registra solo si PlaceholderAPI está instalado (no es obligatorio). Identificador: `clanes`.
Las variables con color devuelven códigos `§` (incluye RGB), listas para chat, tab o scoreboard.

**Tu clan: `%clanes_team_<variable>%`**

| Variable | Devuelve |
|---|---|
| `team_displayname` | Nombre visual con colores (también funciona `team_displaymame`) |
| `team_displayname_plain` / `team_displayname_raw` | Sin colores / con los códigos `&` originales |
| `team_id` | Identificador |
| `team_prefix` / `team_prefix_plain` | Nombre visual + espacio (para el chat); vacío si no hay clan |
| `team_description` / `_plain` / `_raw` | Descripción |
| `team_has` | `true` / `false` |
| `team_role` / `team_role_colored` / `team_role_weight` | Rango (Líder, Co-líder...), con color, y su peso 1-5 |
| `team_is_leader`, `team_is_co_leader`, `team_is_admin`, `team_is_mod`, `team_is_member`, `team_is_staff` | `true` / `false` |
| `team_leader` | Nombre del líder |
| `team_members`, `team_members_online`, `team_members_max` | Cantidad de miembros |
| `team_coleaders`, `team_admins`, `team_mods` | Cantidad por rango |
| `team_open` / `team_type` | `true`/`false` y `Abierto`/`Por invitación` |
| `team_created` / `team_joined` | Fecha de creación del clan / de entrada del jugador |
| `team_position` | Puesto del clan en el ranking (por miembros) |
| `team_invites` | Invitaciones pendientes del jugador |

**Cualquier clan: `%clanes_clan_<id>_<variable>%`**, con las mismas variables de clan
(ejemplo: `%clanes_clan_dragones_displayname%`, `%clanes_clan_dragones_members%`).

**Ranking (por miembros): `%clanes_top_<n>_<variable>%`**
(ejemplo: `%clanes_top_1_displayname%`, `%clanes_top_1_members%`, `%clanes_top_3_leader%`).

**Globales:** `%clanes_total%` (clanes que existen).

Si el jugador no tiene clan: las de texto devuelven `placeholders.no-clan` del `config.yml` (vacío por defecto),
las de números `0` y las de sí/no `false`.

## Archivos
- `config.yml`: límites (largo del ID, nombre, miembros, expiración de invitaciones) y rangos mínimos.
- `messages.yml`: todos los mensajes del chat.
- `data.yml`: datos de los clanes (se guarda solo).

## Permisos
- `clanes.use` (por defecto: todos)
- `clanes.admin` (por defecto: op)
