# Sistema de diseño PAGPA (estándar obligatorio)

La app usa la misma identidad visual que el sistema web (`school-management-system/frontend`):
borgoña UNSCH, dorado institucional, Inter y Outfit. Los tokens se copiaron de
`app/globals.css`, `tailwind.config.ts` y `modules/shared/prime/theme/unsch-lara.css`.

## Reglas

1. **Nada de colores literales fuera de `ui/theme/`.** Usa `MaterialTheme.colorScheme.*` o `PagpaTheme.colors.*`.
   La tarea `checkDesignTokens` corre antes de cada build y **falla** si encuentra `Color(0x…)` o `Color.Red`, etc.
2. **Tipografía solo con `MaterialTheme.typography.*`.** No crear `TextStyle` ni `fontSize` sueltos en pantallas.
3. **Espaciado con `PagpaTheme.spacing.*`** y tamaños con `PagpaTheme.sizes.*`. No usar `16.dp` sueltos para márgenes.
4. **Formas con `MaterialTheme.shapes.*`**: radio base 12dp (`--radius: 0.75rem`) para tarjetas, 14dp (`large`)
   para botones y campos, `SheetShape` (28dp arriba) para hojas inferiores y `PillShape` para chips.
5. **Usar los componentes de `ui/components/`** (`PagpaPrimaryButton`, `PagpaSecondaryButton`,
   `PagpaIconSquareButton`, `PagpaTextLink`, `PagpaTextField`, `PagpaTopBar`, `PagpaModuleCard`, `PagpaEmptyState`…). Si falta uno, se crea ahí con tokens, no en la pantalla.
6. Un nuevo color se agrega **primero** en `Color.kt` (con el nombre del token web) y luego se expone
   en `PagpaColors.kt` o en el `ColorScheme`.

## Archivos

| Archivo | Contenido |
|---|---|
| `ui/theme/Color.kt` | Paleta base (`PagpaPalette`): único lugar con valores hex |
| `ui/theme/PagpaColors.kt` | Esquemas Material 3 claro/oscuro + tokens institucionales extra |
| `ui/theme/Type.kt` | Inter (texto) y Outfit (títulos) |
| `ui/theme/Shape.kt` | Radios y `PillShape` |
| `ui/theme/Spacing.kt` | Escala de espaciado y tamaños |
| `ui/theme/Theme.kt` | `PagpaTheme { }` y accesos `PagpaTheme.colors / spacing / sizes` |
| `ui/components/` | Componentes estándar |
| `res/values/colors.xml` | Espejo mínimo para recursos XML (ícono, fondo de ventana) |

## Medidas de controles

| Control | Medida |
|---|---|
| Botón principal | 52dp de alto, esquinas 14dp, texto en negrita; deshabilitado = `primary` al 45% (nunca gris) |
| Botón de ícono cuadrado | 52×52dp (p. ej. huella junto a "Ingresar") |
| Campo de texto | mín. 52dp, esquinas 14dp, fondo `inputContainer` (`#F8FAFC`), borde `inputBorder` (`#E5E7EB`), foco `primary` |
| Área táctil mínima | 48×48dp (`PagpaTheme.sizes.touchTarget`) |
| Escudo institucional | 76dp (`PagpaTheme.sizes.logo`) |

Los campos de login usan `contentType = ContentType.Username / Password` para el autocompletado del sistema.

## Correspondencia con el web

### Marca

| Token web | Valor | Android |
|---|---|---|
| `--primary-colors-primary-brand` | `#4F000B` | `colorScheme.primary` (claro), `PagpaTheme.colors.brand` |
| `--secondary-colors-primary-brand-dark` | `#3A0008` | `PagpaTheme.colors.brandDark` |
| `--secondary-colors-primary-brand-light` | `#8F1025` | `PagpaTheme.colors.brandLight` |
| `--accent-colors-gold` | `#AF8846` | `colorScheme.secondary`, `PagpaTheme.colors.gold` |
| `--secondary-colors-tan` | `#D6D3C4` | `PagpaTheme.colors.tan` |
| `ivory` | `#FAF7F3` | `colorScheme.surfaceContainerLow` (tarjetas) |

### Semánticos (claro / oscuro)

| Token web | Claro | Oscuro | Material 3 |
|---|---|---|---|
| `--background` | `#FFFFFF` | `#141011` | `background`, `surface` |
| `--foreground` | `#212121` | `#F1ECEA` | `onBackground`, `onSurface` |
| `--card` | `#FFFFFF` | `#1C1718` | `surfaceContainerLow` (oscuro) |
| `--primary` | `#4F000B` | `#E07B8C` | `primary` |
| `--primary-foreground` | `#FFFFFF` | `#1A0A0D` | `onPrimary` |
| `--muted` | `#F5F5F5` | `#292325` | `surfaceVariant` |
| `--muted-foreground` | `#616161` | `#B4ABA7` | `onSurfaceVariant` |
| `--destructive` | `#D04343` | `#EF6C6C` | `error` |
| `--gold` | `#AF8846` | `#CCA766` | `secondary` |
| `--border` | `#EBEBEB` | `#382E30` | `outlineVariant` |
| `--prime-highlight-bg` | `#F7EBEB` | `#3A0008` | `primaryContainer` |

### Utilidades

`success #389F5A` · `error #D04343` · `warning #E5B229` · `info #3A567B` → `PagpaTheme.colors.success / error / warning / info`.

Los neutros `gray-100…900` (con su versión invertida de `html.dark`), `ink`, `line-soft`, `line-warm`,
`wine-deep`, `teal-deep`, acentos y enlaces están en `Color.kt` y `PagpaTheme.colors`.

## Decisiones

- **La barra superior es siempre borgoña** (también en modo oscuro), como la navbar del web.
  En modo oscuro el `primary` se aclara a `#E07B8C` para mantener contraste en botones y foco.
- **Material You (colores dinámicos) desactivado**: la app siempre muestra la identidad UNSCH.
- **Fuentes incluidas en la app** (`res/font`, fuentes variables, licencia OFL en `docs/licenses/`):
  se ven igual sin internet y sin depender de Google Play Services.

## Ejemplo

```kotlin
Text("Notas", style = MaterialTheme.typography.titleLarge)
Spacer(Modifier.height(PagpaTheme.spacing.md))
Icon(icon, null, tint = PagpaTheme.colors.gold)
PagpaPrimaryButton(text = "Guardar", onClick = onSave)
```
