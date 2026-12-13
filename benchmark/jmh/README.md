# JMH benchmarks

[JMH] is a modern benchmarking framework. This project implements a few test benches for the JSON filters included in this Git repository.

# Usage
Run java command line (from project root)

```
java -jar target/benchmarks.jar <benchmark name or empty> -rf json 
```

e.g. from the project root directory

```
mvn clean install && java -jar target/benchmarks.jar -rf json AllFilterBenchmark
```

for all benchmarks. Display the file `jmh-result` with a visualizer like [JMH Visualizer]. Its sidebar can hide benchmark methods and parameter values, such as document sizes.

# Benchmark results

## Comparisons

<!-- The visualizer names each run after the part of its URL that differs from the others. The JDK 25 and JDK 26 URLs use
     different paths to the same branch (main/ and refs/heads/main/) so that the runs are named after the file, not "5" and "6". -->

 * [6.0.7 on JDK 25 and JDK 26](https://mlangc.github.io/jmh-visualizer/?sources=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-6.0.7.jdk25.json,https://raw.githubusercontent.com/skjolber/json-log-filter/refs/heads/main/benchmark/jmh/results/jmh-results-6.0.7.jdk26.json&topBar=off)
 * [5.0.0, 6.0.0 and 6.0.7 on JDK 25](https://mlangc.github.io/jmh-visualizer/?sources=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-5.0.0.jdk25.json,https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-6.0.0.jdk25.json,https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-6.0.7.jdk25.json&topBar=off). Which machine ran each set is not recorded, so part of a difference may come from the machine.

## 6.0.7:

 * [OpenJDK 25+36](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-6.0.7.jdk25.json&topBar=off)
 * [OpenJDK 26.0.1+8](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-6.0.7.jdk26.json&topBar=off)

## 6.0.0:

 * [OpenJDK 25+36](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-6.0.0.jdk25.json&topBar=off)

## 5.0.0:

From 5.0.0 the results are from `CveFilterBenchmark`, which runs the core filters, the Jackson-based filters and json-masker on the same documents.

 * [OpenJDK 25+36](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-5.0.0.jdk25.json&topBar=off)
 * [GraalVM 25+37](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-5.0.0.graalvm.jdk25.json&topBar=off)

## 4.1.2:

Results from the `Cve*FilterBenchmark` classes in the `cve` package.

 * [OpenJDK 17.0.9](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-4.1.2.jdk17.json&topBar=off)

## 3.0.1:

 * AMD Ryzen 5950
 * Fedora Linux 5.16.19-200

 * [1.8.0_322](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-3.0.1.jdk8.json&topBar=off)
 * [11.0.14.1](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-3.0.1.jdk11.json&topBar=off)

## 1.0.17:

 * AMD Ryzen 3700
 * Fedora Linux 5.8.15-201

 * [openjdk-1.8.0_265-b01](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.17.jdk8.json&topBar=off)
 * [openjdk-11.0.8.10-10](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.17.jdk11.json&topBar=off)


## 1.0.16:

 * AMD Ryzen 3700
 * Fedora Linux 5.8.4-200

 * [openjdk-1.8.0.262.b10-1](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.16.jdk8.json&topBar=off)
 * [openjdk-11.0.8.10-2](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.16.jdk11.json&topBar=off)

## 1.0.9:

 * Lenovo T495 (AMD)
 * Fedora Linux 5.7.11-200
 
### Results

 * [openjdk-1.8.0.262.b10-1](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.9.jdk8.json&topBar=off)
 * [openjdk-11.0.8.10-2](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.9.jdk11.json&topBar=off)

## 1.0.8:

 * Lenovo T495 (AMD)
 * Fedora Linux 5.7.11-200
 
Moved from char[] inputs to byte[] inputs to make comparison more fair. 

### Results

 * [openjdk-1.8.0.262.b10-1](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.8.jdk8.json&topBar=off)
 * [openjdk-11.0.8.10-2](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.8.jdk11.json&topBar=off)

## 1.0.2:

### Results

 * [openjdk-1.8.0.252.b09-0](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.2.jdk8.json&topBar=off)
 * [openjdk-11.0.6.10-0](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.2.jdk11.json&topBar=off)

## 1.0.1:
Note that the new feature for max path matches is not tested.

### Platform:

 * AMD Ryzen 3700, 
 * Fedora Linux 5.6.7-300.

### Results

 * [openjdk-1.8.0.252.b09-0](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.1.jdk8.json&topBar=off)
 * [openjdk-11.0.6.10-0](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.1.jdk11.json&topBar=off)

## 1.0.0:

### Platform:

 * AMD Ryzen 3700, 
 * Fedora Linux 5.6.7-300.

### Results

 * [openjdk-1.8.0.252.b09-0](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.0.jdk8.json&topBar=off)
 * [openjdk-11.0.6.10-0](https://mlangc.github.io/jmh-visualizer/?source=https://raw.githubusercontent.com/skjolber/json-log-filter/main/benchmark/jmh/results/jmh-results-1.0.0.jdk11.json&topBar=off)

[JMH]: 				http://openjdk.java.net/projects/code-tools/jmh/
[JMH Visualizer]:	https://mlangc.github.io/jmh-visualizer/
