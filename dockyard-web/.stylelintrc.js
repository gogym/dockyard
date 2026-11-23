module.exports = {
  extends: [
    'stylelint-config-standard',
    'stylelint-config-rational-order',
    'stylelint-config-prettier',
  ],
  // 原来还 extends 了 stylelint-config-recommended-vue，它声明 stylelint-config-recommended>=6，
  // 于是被装成 ESM-only 的 18.x，stylelint 14（CJS）require 不到，任何一次运行都直接报
  // "Could not find stylelint-config-recommended"。这里自己声明 .vue 的解析器，
  // 行为与那个包一致（postcss-html），少一层不可控的传递依赖。
  overrides: [
    {
      files: ['**/*.vue'],
      customSyntax: 'postcss-html',
    },
  ],
  defaultSeverity: 'warning',
  plugins: ['stylelint-order'],
  rules: {
    'at-rule-no-unknown': [
      true,
      {
        ignoreAtRules: ['plugin'],
      },
    ],
    'rule-empty-line-before': [
      'always',
      {
        except: ['after-single-line-comment', 'first-nested'],
      },
    ],
    'selector-pseudo-class-no-unknown': [
      true,
      {
        ignorePseudoClasses: ['deep'],
      },
    ],
  },
};
