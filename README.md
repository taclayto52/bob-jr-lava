# bob-jr-lava

## Talking to Bob
Use `/listen` while in a voice channel, then say "Hey Bob" and he answers "Hi". `/stop-listen` turns it off.

 - Bob only listens to people who used `/listen`, until they use `/stop-listen`, someone uses `/leave`, or he restarts. He is deafened when nobody has.
 - The wake phrase is spotted on Bob's own machine by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). Audio isn't stored or sent anywhere.

## What is next?
 - Generalize the ability to increase/decrease speaking rate. 
    - Toss that into a shared function
 - Move the "meat" of the commands to a different location. It's getting hard to read