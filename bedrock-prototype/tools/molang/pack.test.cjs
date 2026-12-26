const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { test } = require('node:test');
const { Molang } = require('molang');

const root = resolve(__dirname, '../..');
const pack = process.env.LUMITIMBER_PACK || resolve(root, 'src/pack');
const read = file => JSON.parse(readFileSync(resolve(pack, file), 'utf8'));
const model = material => read('entity/trees/' + material + '.entity.json')['minecraft:client_entity'].description;
const catalog = JSON.parse(readFileSync(resolve(root, 'tree-materials.json'), 'utf8'));
const controllers = read('render_controllers/tree.render_controllers.json').render_controllers;
const animation = read('animations/tree.animation.json').animations['animation.lumitimber.tree_transform'];
const palette = readFileSync(resolve(root, '../src/main/resources/foliage-colors.properties'), 'utf8')
    .split(/\r?\n/).filter(line => line && !line.startsWith('#')).map(line => line.split('='));
const fixed = { spruce_leaves: '619961', birch_leaves: '80a755', mangrove_leaves: '92c648' };
const close = (actual, expected, context) => assert.ok(Math.abs(actual - expected) < 1e-6,
    context + ' expected ' + expected + ', got ' + actual);

function run(entity, properties, variant = 0, delta = 1 / 60) {
    const interpreter = new Molang({ query: {
        variant,
        delta_time: delta,
        has_property: key => Number(key in properties),
        property: key => {
            assert.ok(key in properties, 'Read unavailable property ' + key);
            return properties[key];
        },
    } });
    const evaluate = expression => typeof expression === 'number' ? expression : interpreter.execute(expression);
    const frame = () => entity.scripts.pre_animation.forEach(evaluate);
    entity.scripts.initialize.forEach(evaluate);
    frame();
    return { evaluate, frame };
}

function rotation(rx = 0, ry = 0, rz = 0) {
    return { 'lumitimber:rx': rx, 'lumitimber:ry': ry, 'lumitimber:rz': rz };
}

test('foliage controllers retain source RGB or use their species fallback', t => {
    assert.ok(palette.length > 0);
    let checks = 0;
    for (const [material, entry] of Object.entries(catalog)) {
        if (!entry.tint) continue;
        const entity = model(material);
        const packed = entity.materials.default === 'entity_alphatest_change_color';
        const outputs = new Set();
        for (const [biome, color] of palette) {
            const hex = fixed[material] || color;
            const channels = Array.from(Buffer.from(hex, 'hex'), byte => byte / 255);
            const cases = ['normal', 'missing', 'white', 'partial'];
            if (packed) cases.push('packedOnly', 'packedWithWhite', 'packedWithProperties');
            for (const state of cases) {
                const properties = rotation();
                const usePacked = state.startsWith('packed');
                const ready = state === 'normal' || usePacked;
                if (state !== 'missing' && state !== 'packedOnly') {
                    for (const [i, channel] of [...'rgb'].entries()) {
                        if (state === 'partial' && i === 1) continue;
                        properties['lumitimber:tint_' + channel] =
                            state === 'normal' || state === 'packedWithProperties' ? channels[i] : 1;
                    }
                }
                const { evaluate } = run(entity, properties, usePacked ? parseInt(hex, 16) : 0);
                const context = [material, biome, state].join(' ');
                for (const [i, channel] of [...'rgb'].entries()) {
                    close(evaluate('variable.tint_' + channel), (ready ? channels : entry.tint)[i], context);
                }
                for (const key of entity.render_controllers) {
                    const overlay = controllers[key].overlay_color;
                    const rgba = Array.from('rgba', channel => evaluate(overlay[channel]));
                    assert.ok(rgba.every(value => value >= 0 && value <= 1), context);
                    assert.ok(rgba[3] > 0 && rgba[3] < 1, context);
                    if (state === (packed ? 'packedWithProperties' : 'normal')) outputs.add(rgba.join(','));
                    if (!usePacked) {
                        for (let i = 0; i < 3; i++) close(rgba[i], (ready ? channels : entry.tint)[i], context);
                    }
                    checks++;
                }
            }
        }
        if (!fixed[material]) assert.ok(outputs.size > 1, material + ' lost biome variation');
    }
    assert.ok(checks > 0);
    t.diagnostic(checks + ' controller checks over ' + palette.length + ' biomes');
});

test('an already visible oak leaf picks up delayed biome properties', () => {
    const oak = model('oak_leaves');
    const properties = rotation();
    const { evaluate, frame } = run(oak, properties);
    const [r, g, b] = [0x6a / 255, 0x70 / 255, 0x39 / 255];
    Object.assign(properties, { 'lumitimber:tint_r': r, 'lumitimber:tint_g': g, 'lumitimber:tint_b': b });
    frame();
    close(evaluate('variable.tint_r'), r, 'swamp red');
    close(evaluate('variable.tint_g'), g, 'swamp green');
    close(evaluate('variable.tint_b'), b, 'swamp blue');
});

test('rotation follows property updates and converges without overshoot', () => {
    const log = model('oak_log');
    for (const rate of [20, 30, 60, 120]) {
        const properties = rotation();
        const { evaluate, frame } = run(log, properties, 0, 1 / rate);
        for (const target of [30, 88, 83.5, 88]) {
            properties['lumitimber:rz'] = -target;
            const angle = animation.bones.rotation_z.rotation[2];
            let previous = evaluate(angle);
            for (let i = 0; i < rate; i++) {
                frame();
                const current = evaluate(angle);
                assert.ok(current >= Math.min(previous, target) && current <= Math.max(previous, target));
                previous = current;
            }
            close(previous, target, 'rotation_z at ' + rate + ' Hz');
        }
    }
});
