### MAIL-BACKOFF-1 — The delay after the k-th failure is the initial delay doubled k-1 times, capped at the maximum, for ever
- **kind:** req
- **depends:** MAIL-CONFIG-6

`delay(k) = min(mail.retry.initial-delay-seconds * 2^(k-1), mail.retry.max-delay-seconds)` seconds for k = 1, 2, 3, and so on. With the defaults the sequence is 60, 120, 240, 480, 960, 1920 and then 3600 seconds for every k from 7 on. There is no attempt limit: a temporary failure delays a message, it never drops it. The computation does not overflow for any k, and an initial delay above the maximum yields the maximum from the first failure.

### MAIL-BACKOFF-2 — A message's own back-off is delay(k) of its own attempt count
- **kind:** req
- **depends:** MAIL-BACKOFF-1, MAIL-SENDER-7

After a temporary failure the next-attempt time of the row is the failure time plus `delay(k)` where k is the row's attempt count after the increase of MAIL-SENDER-7. The sequence of one message is independent of every other message and of the pause of the whole sender.

### MAIL-BACKOFF-3 — After a batch ends with a server or configuration failure the whole sender claims nothing for delay(j), j counting consecutive failing batches
- **kind:** req
- **depends:** MAIL-BACKOFF-1, MAIL-SENDER-10, MAIL-SENDER-2

The j-th batch in a row that ends with a server or configuration failure pauses the sender for `delay(j)` seconds from the end of that batch (MAIL-BACKOFF-1): no claim and no sending happen during the pause, the gauge refresh of each poll goes on (MAIL-SENDER-2), and the first poll after the pause claims normally. A batch handed to the connector that ends without a server or configuration failure resets j to zero; a claim that found no row neither pauses nor resets. With the defaults the pauses are 60, 120, 240 seconds and so on up to every 3600 seconds for ever.
