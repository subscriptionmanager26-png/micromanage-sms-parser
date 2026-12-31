# Contributing

Thanks for helping the parser read more messages correctly.

## Never post real messages

Every SMS in issues, pull requests and tests must be made up. Before you share a message that was misread:

1. Replace every name with a made-up one.
2. Replace account and card digits with `1234` or `XX1234`, phone numbers with `9000000000`, and UPI IDs with
   something like `shop.fake@okaxis`.
3. Change the amounts, balances, dates and reference numbers.
4. Never share one-time codes, passwords or links from the message.

Keep the shape of the message (the words, punctuation and line breaks the bank uses), because that is what the parser reads.

## Pull requests

- Add a test with a made-up message for every format you add or fix.
- Run `./gradlew test` before you open the pull request.
- Don't add `.tsv` or `.csv` files of messages.

## Sign-off

Sign off each commit (`git commit -s`) to confirm you wrote the change and may contribute it under the Apache License 2.0
([Developer Certificate of Origin](https://developercertificate.org/)).
