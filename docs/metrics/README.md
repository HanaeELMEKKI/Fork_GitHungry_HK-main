# Metrics

Raw output of every measurement for Phase IV. Each folder is one snapshot of the code:

- `phase3/` measured at the tag `phase3`, before any Phase IV change
- `phase4-refactored/` measured at the tag `phase4-refactored`
- `phase4/` measured at the tag `phase4`

## Tool and settings

Lizard 1.26.1 with its default settings (warning threshold: cyclomatic complexity 15). Every snapshot uses the same command, so the numbers can be compared.

```
pip install lizard==1.26.1
git checkout <tag>
lizard -l java -l javascript application domain technical-services ui > lizard.txt
lizard -l java -l javascript --csv application domain technical-services ui > lizard.csv
```

Run it from the repository root. The `test` folder is not measured.
