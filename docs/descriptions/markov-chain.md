Finds the lineup with the highest expected runs without simulating any games.

### Scoring a lineup

The Monte Carlo optimizers estimate a lineup's score by simulating lots of games and averaging the results. The best lineups are often only hundredths of a run apart, so it takes a very large number of games to tell them apart.

This optimizer calculates that average directly, using a [Markov chain](https://en.wikipedia.org/wiki/Markov_chain). At any point in an inning there are only 24 possible situations: 0, 1, or 2 outs, and a runner on or off of each base. Starting with nobody on and nobody out, it updates the probability of each situation batter by batter, adding up the runs, until the inning is all but certain to be over. It also tracks who is likely to lead off the next inning.

It uses the same rules as the Monte Carlo optimizers:

- Hits advance every runner by the number of bases the hit was worth (walks count as singles)
- Runners don't advance on outs
- Reaching on an error counts as an out

### What about innings that never end?

There's no limit to how many batters can come up in an inning, but long innings are so unlikely that they barely affect the average. As long as somebody in the lineup makes outs, the probability that the inning is still going keeps shrinking toward zero. The calculation stops after 30 batters by default, which you can change with the Batters option.

For typical lineups, where players get on base about half the time, stopping there leaves out less than a ten-thousandth of a run per game. The better the hitters, the more it leaves out: for a lineup that gets on base two thirds of the time, it's about a hundredth of a run.

### Finding the best lineup

If there are 100,000 possible lineups or fewer, it checks all of them. The result is guaranteed to be the best, and it includes a histogram of every lineup's score. You can change the limit with the ExhaustiveLimit option.

Otherwise, it starts with a random lineup and makes small changes (e.g. swapping two batters), keeping any that help, until no change does. It repeats this from many random starting lineups and returns the best one it found. This isn't guaranteed to be the best possible lineup, but the result shows how many of the searches ended with the same score. If that's most of them, you can be confident in the result. If it's only one or two, try more restarts.
